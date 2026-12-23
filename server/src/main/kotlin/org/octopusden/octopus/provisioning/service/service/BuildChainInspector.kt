package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.service.client.TeamcityAutomationClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.BuildChainInspection
import org.octopusden.octopus.provisioning.service.model.ConfigurationRef
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainMarkerDTO
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainState
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainStateDTO
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class BuildChainInspector(
    private val client: TeamcityAutomationClient,
) {
    /**
     * Classifies the build chain of [component] for [minorVersion] under [parentProjectId] (the effective values) from
     * teamcity-automation's state. Read-only: nothing is created.
     *
     * - Absent: `NOT_STARTED`, or `EXISTING` naming the older chains when there are any.
     * - Complete: `DONE` when the marker names this component and minor version, the project is under
     *   [parentProjectId] and the marker's configuration id is that of [configuration]; else `CONFLICT` with what
     *   differs. The parent is where the project is now, compared ignoring case like the allow-list. The configuration
     *   version is not compared, so a finished chain stays `DONE` when the catalogue version is bumped.
     * - Incomplete: `CONFLICT`, with or without a marker of this service.
     * - A state this client does not know, or a teamcity-automation failure: `UNKNOWN`. Any other failure propagates.
     */
    fun inspect(
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
        parentProjectId: String,
        minorVersion: String,
    ): BuildChainInspection {
        val componentId = UUID.fromString(component.id)
        val state =
            try {
                client.getState(componentId, minorVersion, component.name, parentProjectId)
            } catch (e: ProvisioningException) {
                if (e.errorCode != ErrorCode.TEAMCITY_AUTOMATION_ERROR) throw e
                return BuildChainInspection(ProvisioningState.UNKNOWN, e.message)
            }
        return when (state.state) {
            BuildChainState.ABSENT -> absent(state)
            BuildChainState.COMPLETE -> complete(state, componentId, configuration, parentProjectId, minorVersion)
            BuildChainState.INCOMPLETE -> incomplete(state)
            BuildChainState.UNKNOWN ->
                BuildChainInspection(
                    ProvisioningState.UNKNOWN,
                    "teamcity-automation reported a state of project '${state.projectId}' this service does not know",
                )
        }
    }

    private fun absent(state: BuildChainStateDTO) =
        if (state.olderChains.isEmpty()) {
            BuildChainInspection(ProvisioningState.NOT_STARTED)
        } else {
            val ids = state.olderChains.joinToString(", ") { "'${it.projectId}'" }
            BuildChainInspection(ProvisioningState.EXISTING, "Older build chains exist: $ids")
        }

    private fun incomplete(state: BuildChainStateDTO) =
        conflict(
            if (state.marker == null) {
                "Project '${state.projectId}' exists without a marker of this service"
            } else {
                "The creation of project '${state.projectId}' did not finish"
            },
        )

    private fun complete(
        state: BuildChainStateDTO,
        componentId: UUID,
        configuration: ProvisioningConfiguration,
        parentProjectId: String,
        minorVersion: String,
    ): BuildChainInspection {
        val marker = state.marker ?: return conflict("Project '${state.projectId}' has no marker of this service")
        val differences = differences(marker, state.parentProjectId, componentId, configuration, parentProjectId, minorVersion)
        return if (differences.isEmpty()) {
            BuildChainInspection(ProvisioningState.DONE)
        } else {
            conflict("Project '${state.projectId}' differs: ${differences.joinToString("; ")}")
        }
    }

    private fun differences(
        marker: BuildChainMarkerDTO,
        currentParent: String?,
        componentId: UUID,
        configuration: ProvisioningConfiguration,
        parentProjectId: String,
        minorVersion: String,
    ) = listOfNotNull(
        differs("component", marker.componentId, componentId),
        differs("minor version", marker.minorVersion, minorVersion),
        if (currentParent.equals(parentProjectId, ignoreCase = true)) null else differs("parent project", currentParent, parentProjectId),
        differs("configuration", configurationIdOf(marker.provisioningConfiguration), configuration.id),
    )

    private fun configurationIdOf(recorded: String) = ConfigurationRef.parse(recorded)?.id ?: recorded

    private fun differs(
        what: String,
        found: Any?,
        expected: Any,
    ) = if (found == expected) null else "$what is $found, expected $expected"

    private fun conflict(detail: String) = BuildChainInspection(ProvisioningState.CONFLICT, detail)
}
