package org.octopusden.octopus.provisioning.service.service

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
        val parent = effectiveParent(configuration, requested)?.takeIf { it.isNotBlank() }
        val minorVersion = (configuration.buildChain.minorVersion ?: requested.minorVersion)?.takeIf { it.isNotBlank() }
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

    private fun effectiveParent(
        configuration: ProvisioningConfiguration,
        request: BuildChainRequest?,
    ) = configuration.buildChain.parentProjectId ?: request?.parentProjectId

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
     * Creates the repositories of the component that are still missing or unfinished, using the caller's
     * [bearerToken] for the components registry. Every repository is read, and every template downloaded and
     * filled, before the first one is written, so a conflict or a failure before that creates nothing. A failing
     * write stops the request; what was created stays, and repeating the request continues. While the build chain
     * step is enabled, the build chain parent project in effect (the fixed one, else the requested one) must also be
     * allowed. The build chain is not started yet.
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
            authorizer.authorize(componentId, bearerToken, { it.vcsEntries().map { entry -> entry.vcsPath }.distinct() })
        val configuration = configurationService.select(component.toOrigin(), request.configurationId)
        requestFieldChecker.check(configuration, request)
        if (buildChainEnabled) {
            // the checker has refused an open parent project without a value
            val parent = effectiveParent(configuration, request.buildChain)
            authorizer.authorizeBuildChainParent(requireNotNull(parent))
        }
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
