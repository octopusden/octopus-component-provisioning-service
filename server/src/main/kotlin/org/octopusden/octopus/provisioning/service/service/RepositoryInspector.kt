package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.service.client.VcsFacadeRepositoryClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.ProvisioningMarker
import org.octopusden.octopus.provisioning.service.model.RepositoryInspection
import org.octopusden.octopus.provisioning.service.model.RepositoryTarget
import org.octopusden.octopus.provisioning.service.model.TemplateSelection
import org.octopusden.octopus.vcsfacade.client.common.dto.RepositoryState
import org.octopusden.octopus.vcsfacade.client.common.dto.RepositoryStatus
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class RepositoryInspector(
    private val vcsClient: VcsFacadeRepositoryClient,
    private val templateSelector: TemplateSelector,
) {
    /**
     * Classifies the repository of [target] from vcs-facade's state. Read-only: nothing is created or written.
     *
     * - `useExisting`: `EXISTING`, vcs-facade is not called (see [confirmExists] for the check before a chain is created).
     * - A vcs-facade failure while reading: `UNKNOWN`. Any other failure propagates.
     * - Missing: `NOT_STARTED`.
     * - Present without our marker for [component]: `CONFLICT` with `REPOSITORY_EXISTS`.
     * - Our marker and commits: `DONE` when the root commit marker equals the description, else `CONFLICT` with `REPOSITORY_EXISTS`.
     *   Nothing else is compared, so a finished repository stays `DONE` when the configuration changes.
     * - Our marker, no commits and no template recorded: `DONE`, there is nothing to push. Nothing is compared.
     * - Our marker, no commits and a template recorded: `CONFLICT` with `REPOSITORY_CONFLICT` when the default branch,
     *   the template or the inputs differ from the current ones, else `IN_PROGRESS` with the recorded description. The
     *   configuration id and version are not compared.
     *
     * @throws ProvisioningException with [ErrorCode.INVALID_REQUEST] when the template cannot be selected for
     * [component] (only asked for a missing or unfinished repository)
     */
    fun inspect(
        target: RepositoryTarget,
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
    ): RepositoryInspection {
        if (target.useExisting) return RepositoryInspection(ProvisioningState.EXISTING)
        return readOrUnknown(target) { state -> classify(state, target, component, configuration) }
    }

    /**
     * Confirms that the `useExisting` repository of [target] is there, from vcs-facade's state. Read-only.
     *
     * - Present: `EXISTING`, whatever its marker or content.
     * - A vcs-facade failure while reading: `UNKNOWN`. Any other failure propagates.
     *
     * @throws ProvisioningException with [ErrorCode.INVALID_REQUEST] naming the URL when the repository is missing
     */
    fun confirmExists(target: RepositoryTarget): RepositoryInspection =
        readOrUnknown(target) { state ->
            if (state.status == RepositoryStatus.MISSING) {
                throw ProvisioningException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.INVALID_REQUEST,
                    "The repository ${target.url} is chosen as useExisting but does not exist",
                )
            }
            RepositoryInspection(ProvisioningState.EXISTING)
        }

    private fun readOrUnknown(
        target: RepositoryTarget,
        onState: (RepositoryState) -> RepositoryInspection,
    ): RepositoryInspection {
        val state =
            try {
                vcsClient.getState(target.url)
            } catch (e: ProvisioningException) {
                if (e.errorCode != ErrorCode.VCS_FACADE_ERROR) throw e
                return RepositoryInspection(ProvisioningState.UNKNOWN, e.message)
            }
        return onState(state)
    }

    private fun classify(
        state: RepositoryState,
        target: RepositoryTarget,
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
    ): RepositoryInspection {
        if (state.status == RepositoryStatus.MISSING) {
            val selection = templateSelector.select(target.template, component)
            return RepositoryInspection(
                ProvisioningState.NOT_STARTED,
                marker = expectedMarker(target, component, configuration, selection).format(),
                selection = selection,
            )
        }
        val recorded = state.marker.orEmpty()
        val parsed = ProvisioningMarker.parse(recorded)
        if (parsed == null || parsed.componentId != component.id) {
            return conflict(ErrorCode.REPOSITORY_EXISTS, "The repository was not created for this component: ${found(state)}")
        }
        if (state.hasCommits) return inspectFinished(state, recorded)
        return inspectUnfinished(parsed, recorded, state, target, component, configuration)
    }

    private fun inspectFinished(
        state: RepositoryState,
        recorded: String,
    ) = if (state.rootCommitMarker == recorded) {
        RepositoryInspection(ProvisioningState.DONE)
    } else {
        conflict(
            ErrorCode.REPOSITORY_EXISTS,
            "The root commit marker differs from the description (copied history, or a push by someone else " +
                "into an unfinished repository): ${found(state)}",
        )
    }

    private fun inspectUnfinished(
        parsed: ProvisioningMarker,
        recorded: String,
        state: RepositoryState,
        target: RepositoryTarget,
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
    ): RepositoryInspection {
        if (parsed.template == null) return RepositoryInspection(ProvisioningState.DONE)
        if (state.defaultBranch != null && state.defaultBranch != target.branch) {
            return conflict(
                ErrorCode.REPOSITORY_CONFLICT,
                "The default branch of the repository is ${state.defaultBranch}, expected ${target.branch}",
            )
        }
        val selection = templateSelector.select(target.template, component)
        val expected = expectedMarker(target, component, configuration, selection)
        if (parsed.template != expected.template || parsed.hash != expected.hash) {
            return conflict(
                ErrorCode.REPOSITORY_CONFLICT,
                "The template or inputs (branch, template, parameter values) recorded in the description differ from " +
                    "the current ones, nothing is pushed: ${found(state)}",
            )
        }
        return RepositoryInspection(ProvisioningState.IN_PROGRESS, marker = recorded, selection = selection)
    }

    private fun expectedMarker(
        target: RepositoryTarget,
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
        selection: TemplateSelection?,
    ) = ProvisioningMarker.of(component.id, configuration.id, configuration.version, target.branch, selection)

    private fun found(state: RepositoryState): String {
        val description = state.marker?.takeIf { it.isNotBlank() }?.let { "description '$it'" } ?: "no description"
        return description + state.rootCommitMarker?.let { ", root commit marker '$it'" }.orEmpty()
    }

    private fun conflict(
        errorCode: ErrorCode,
        detail: String,
    ) = RepositoryInspection(ProvisioningState.CONFLICT, detail, errorCode = errorCode)
}
