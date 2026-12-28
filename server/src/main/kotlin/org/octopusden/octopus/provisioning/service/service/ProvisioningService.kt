package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainStatus
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningStatus
import org.octopusden.octopus.provisioning.common.dto.provisioning.RepositoryStatus
import org.octopusden.octopus.provisioning.service.client.ComponentsRegistryClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.BuildChainInspection
import org.octopusden.octopus.provisioning.service.model.RepositoryInspection
import org.octopusden.octopus.provisioning.service.model.RepositoryTarget
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class ProvisioningService(
    private val authorizer: ProvisioningAuthorizer,
    private val componentsRegistryClient: ComponentsRegistryClient,
    private val configurationService: ProvisioningConfigurationService,
    private val requestFieldChecker: RequestFieldChecker,
    private val repositoryTargets: RepositoryTargets,
    private val inspector: RepositoryInspector,
    private val buildChainInspector: BuildChainInspector,
    private val provisioner: RepositoryProvisioner,
    private val buildChainProvisioner: BuildChainProvisioner,
    properties: ComponentProvisioningProperties,
) {
    private val buildChainEnabled = properties.buildChain.enabled

    /**
     * The state of each repository of the component, as found on it, and of the build chain. Read-only, for any
     * caller the components registry lets read the component: [bearerToken] is the caller's own. A `useExisting` chosen
     * when provisioning is not remembered, so such a repository shows what is found on it. A repository whose template
     * cannot be selected is `UNKNOWN` with the reason; the others are still reported.
     *
     * The build chain is read only while the build chain step is enabled, else it is `NOT_STARTED` and
     * teamcity-automation is not called. Its parent project and minor version are the fixed ones of the configuration,
     * else those of [buildChain]; a fixed value wins over a different one given. When either is missing or blank the
     * chain is `UNKNOWN` with the missing fields named, and teamcity-automation is not called.
     *
     * @throws ProvisioningException with [ErrorCode.CONFIGURATION_NOT_FOUND] when there is no configuration for the
     * origin of the component, or without an origin
     */
    fun getStatus(
        componentId: String,
        bearerToken: String,
        buildChain: BuildChainRequest = BuildChainRequest(),
    ): ProvisioningStatus {
        val component = componentsRegistryClient.getComponent(componentId, bearerToken)
        val configuration = configurationService.select(component.toOrigin())
        val targets = repositoryTargets.of(component, configuration, ProvisioningRequest())
        return ProvisioningStatus(
            componentId = component.id,
            configurationId = configuration.id,
            configurationVersion = configuration.version,
            repositories =
                targets.map { target ->
                    val inspection = inspectOrUnknown(target, component, configuration)
                    RepositoryStatus(target.url, inspection.state, inspection.detail)
                },
            buildChain = inspectBuildChain(component, configuration, buildChain).let { BuildChainStatus(it.state, it.detail) },
        )
    }

    private fun inspectBuildChain(
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
        requested: BuildChainRequest,
    ): BuildChainInspection {
        if (!buildChainEnabled) return BuildChainInspection(ProvisioningState.NOT_STARTED)
        val effective = configuration.buildChain.filledFrom(requested)
        val parent = effective.parentProjectId?.takeIf { it.isNotBlank() }
        val minorVersion = effective.minorVersion?.takeIf { it.isNotBlank() }
        val missing = listOfNotNull("parentProjectId".takeIf { parent == null }, "minorVersion".takeIf { minorVersion == null })
        if (parent == null || minorVersion == null) {
            return BuildChainInspection(
                ProvisioningState.UNKNOWN,
                "The build chain cannot be read without ${missing.joinToString(" and ")}: " +
                    "the configuration leaves it open and the request gives none",
            )
        }
        return buildChainInspector.inspect(component, configuration, parent, minorVersion)
    }

    private fun inspectOrUnknown(
        target: RepositoryTarget,
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
    ) = try {
        inspector.inspect(target, component, configuration)
    } catch (e: ProvisioningException) {
        if (e.errorCode != ErrorCode.INVALID_REQUEST) throw e
        RepositoryInspection(ProvisioningState.UNKNOWN, e.message)
    }

    /**
     * Creates the repositories of the component that are still missing or unfinished and, while the build chain step
     * is enabled, its build chain, using the caller's [bearerToken] for the components registry. While the build chain
     * step is enabled, a `useExisting` repository is read from vcs-facade first and must be there, whatever its marker
     * or content, so a chain is never created on a repository that does not exist; while it is disabled such a
     * repository is not read. Every repository and the build chain are read, and every template downloaded and filled,
     * before the first write, so a conflict or a failure before that creates nothing. The repositories are written
     * first, then the build chain, and only when it was read as not started: a finished or existing one is left alone
     * and reported as found. A failing write stops the request; what was created stays, and repeating the request
     * continues. One request sends at most one create for the build chain: when that fails the repositories stay, and a
     * repeated request creates the chain only if it still reads it as not started. After a partly created chain the next
     * request finds it incomplete, which is a conflict for an operator to resolve. While the build chain step is
     * enabled, a parent project that teamcity-automation-service refuses is only found when the chain is created, after
     * the repositories. While it is disabled the build chain is neither read nor created and is reported `NOT_STARTED`.
     *
     * A write failure throws, so the build chain is only reached when every repository is done or existing.
     *
     * @throws ProvisioningException with [HttpStatus.UNPROCESSABLE_ENTITY] and [ErrorCode.INVALID_REQUEST] when a
     * `useExisting` repository does not exist while the build chain step is enabled, or when
     * teamcity-automation-service cannot build a chain for the component (found when the chain is created, after the
     * repositories); with [HttpStatus.CONFLICT] when a repository or the build chain conflicts; with
     * [HttpStatus.BAD_GATEWAY] and [ErrorCode.VCS_FACADE_ERROR] or [ErrorCode.TEAMCITY_AUTOMATION_ERROR] when one
     * could not be read, or when teamcity-automation-service refuses the build chain parent project as the chain is
     * created
     */
    fun provision(
        componentId: String,
        bearerToken: String,
        request: ProvisioningRequest,
    ): ProvisioningStatus {
        val component = authorizer.authorize(componentId, bearerToken)
        val configuration = configurationService.select(component.toOrigin(), request.configurationId)
        requestFieldChecker.check(configuration, request)
        val buildChain = configuration.buildChain.filledFrom(request.buildChain)
        val targets = repositoryTargets.of(component, configuration, request)
        val inspections =
            targets.map { target ->
                if (buildChainEnabled && target.useExisting) {
                    inspector.confirmExists(target)
                } else {
                    inspector.inspect(target, component, configuration)
                }
            }
        failOnConflictOrUnknown(targets, inspections)
        val chainInspection = if (buildChainEnabled) readBuildChain(component, configuration, buildChain) else null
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
            buildChain = createBuildChain(component, configuration, buildChain, chainInspection),
        )
    }

    private fun readBuildChain(
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
        buildChain: BuildChain,
    ): BuildChainInspection {
        // while enabled, the checker has refused an open build chain field without a value
        val parent = requireNotNull(buildChain.parentProjectId)
        val inspection = buildChainInspector.inspect(component, configuration, parent, requireNotNull(buildChain.minorVersion))
        val code =
            when (inspection.state) {
                ProvisioningState.CONFLICT -> HttpStatus.CONFLICT to ErrorCode.BUILD_CHAIN_CONFLICT
                ProvisioningState.UNKNOWN -> HttpStatus.BAD_GATEWAY to ErrorCode.TEAMCITY_AUTOMATION_ERROR
                else -> return inspection
            }
        // a conflict or an unknown state always carries its detail, see BuildChainInspector
        throw ProvisioningException(code.first, code.second, requireNotNull(inspection.detail))
    }

    /** [inspection] is null while the build chain step is disabled. */
    private fun createBuildChain(
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
        buildChain: BuildChain,
        inspection: BuildChainInspection?,
    ): BuildChainStatus {
        if (inspection == null) return BuildChainStatus(ProvisioningState.NOT_STARTED)
        if (inspection.state != ProvisioningState.NOT_STARTED) return BuildChainStatus(inspection.state, inspection.detail)
        buildChainProvisioner.create(component, configuration, buildChain)
        return BuildChainStatus(ProvisioningState.DONE)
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
