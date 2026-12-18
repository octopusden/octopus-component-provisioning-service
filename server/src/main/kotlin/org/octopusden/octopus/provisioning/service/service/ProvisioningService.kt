package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainStatus
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningStatus
import org.octopusden.octopus.provisioning.common.dto.provisioning.RepositoryStatus
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.RepositoryInspection
import org.octopusden.octopus.provisioning.service.model.RepositoryTarget
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class ProvisioningService(
    private val authorizer: ProvisioningAuthorizer,
    private val configurationService: ProvisioningConfigurationService,
    private val requestFieldChecker: RequestFieldChecker,
    private val repositoryTargets: RepositoryTargets,
    private val inspector: RepositoryInspector,
    private val provisioner: RepositoryProvisioner,
) {
    /** The state of each repository and of the build chain of the component. */
    @Suppress("UnusedParameter") // the status is read in a later step
    fun getStatus(componentId: String): ProvisioningStatus =
        throw ProvisioningException(HttpStatus.NOT_IMPLEMENTED, ErrorCode.NOT_IMPLEMENTED, "Not implemented yet")

    /**
     * Creates the repositories of the component that are still missing or unfinished, using the caller's
     * [bearerToken] for the components registry. Every repository is read, and every template downloaded and
     * filled, before the first one is written, so a conflict or a failure before that creates nothing. A failing
     * write stops the request; what was created stays, and repeating the request continues. The build chain is not
     * started yet.
     *
     * @throws ProvisioningException with [HttpStatus.CONFLICT] when a repository conflicts, or
     * [HttpStatus.BAD_GATEWAY] with [ErrorCode.VCS_FACADE_ERROR] when one could not be read
     */
    fun provision(
        componentId: String,
        bearerToken: String,
        request: ProvisioningRequest,
    ): ProvisioningStatus {
        val component =
            authorizer.authorize(
                componentId,
                bearerToken,
                { it.vcsEntries().map { entry -> entry.vcsPath }.distinct() },
                request.buildChain?.parentProjectId,
            )
        val configuration = configurationService.select(component.toOrigin(), request.configurationId)
        requestFieldChecker.check(configuration, request)
        val targets = repositoryTargets.of(component, configuration, request)
        val inspections = targets.map { inspector.inspect(it, component, configuration) }
        failOnConflictOrUnknown(targets, inspections)
        val pending = targets.zip(inspections).filter { (_, inspection) -> needsCreate(inspection) }
        val contents = pending.map { (_, inspection) -> provisioner.prepare(inspection) }
        pending.zip(contents).forEach { (pair, content) -> provisioner.create(pair.first, pair.second, content) }
        return ProvisioningStatus(
            componentId = component.id,
            configurationId = configuration.id,
            configurationVersion = configuration.version,
            repositories =
                targets.zip(inspections).map { (target, inspection) ->
                    val state = if (needsCreate(inspection)) ProvisioningState.DONE else inspection.state
                    RepositoryStatus(target.url, state)
                },
            buildChain = BuildChainStatus(ProvisioningState.NOT_STARTED),
        )
    }

    private fun needsCreate(inspection: RepositoryInspection) =
        inspection.state == ProvisioningState.NOT_STARTED || inspection.state == ProvisioningState.IN_PROGRESS

    private fun failOnConflictOrUnknown(
        targets: List<RepositoryTarget>,
        inspections: List<RepositoryInspection>,
    ) {
        val found = targets.zip(inspections)
        val conflicts = found.filter { (_, inspection) -> inspection.state == ProvisioningState.CONFLICT }
        if (conflicts.isNotEmpty()) {
            // a conflict always carries its code, see RepositoryInspector
            throw ProvisioningException(HttpStatus.CONFLICT, requireNotNull(conflicts.first().second.errorCode), lines(conflicts))
        }
        val unknown = found.filter { (_, inspection) -> inspection.state == ProvisioningState.UNKNOWN }
        if (unknown.isNotEmpty()) throw ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.VCS_FACADE_ERROR, lines(unknown))
    }

    private fun lines(found: List<Pair<RepositoryTarget, RepositoryInspection>>) =
        found.joinToString("\n") { (target, inspection) -> "Repository ${target.url}: ${inspection.detail}" }
}
