package org.octopusden.octopus.provisioning.service.client

import feign.FeignException
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.teamcityautomationservice.client.TeamcityAutomationServiceClient
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainDTO
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainStateDTO
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.CreateBuildChainRequest
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.AlreadyExistsException
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.PartiallyCreatedException
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.TeamcityAutomationServiceException
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.UnsupportedComponentException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.util.UUID

/** Reads and creates build chains through teamcity-automation-service; its failures become [ProvisioningException]. */
@Component
class TeamcityAutomationClient(
    private val client: TeamcityAutomationServiceClient,
) {
    /** The state of the build chain of the component and minor version under the parent project. */
    fun getState(
        componentId: UUID,
        minorVersion: String,
        component: String,
        parentProjectId: String,
    ): BuildChainStateDTO = translateFailures { client.getBuildChainState(componentId, minorVersion, component, parentProjectId) }

    /** Creates the build chain. A create is not idempotent, so this method does not retry a failed call. */
    fun create(request: CreateBuildChainRequest): BuildChainDTO = translateFailures { client.createBuildChain(request) }

    // IllegalStateException is what the client's error decoder throws for an error code it does not know.
    private fun <T> translateFailures(call: () -> T): T =
        try {
            call()
        } catch (e: TeamcityAutomationServiceException) {
            throw toProvisioningException(e)
        } catch (e: FeignException) {
            throw automationError(e)
        } catch (e: IllegalStateException) {
            throw automationError(e)
        }

    private fun toProvisioningException(e: TeamcityAutomationServiceException): ProvisioningException =
        when (e) {
            is AlreadyExistsException ->
                ProvisioningException(
                    HttpStatus.CONFLICT,
                    ErrorCode.BUILD_CHAIN_CONFLICT,
                    "The build chain conflicts with project '${e.projectId}'" + e.reason?.let { " ($it)" }.orEmpty() + ": ${e.message}",
                )
            is PartiallyCreatedException ->
                ProvisioningException(
                    HttpStatus.BAD_GATEWAY,
                    ErrorCode.TEAMCITY_AUTOMATION_ERROR,
                    "teamcity-automation-service created project '${e.projectId}' only partly: ${e.message}",
                )
            // the build system or VCS roots of the component cannot become a chain, so repeating the request does not help
            is UnsupportedComponentException ->
                ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, "${e.message}")
            else -> automationError(e)
        }

    private fun automationError(e: Exception) =
        ProvisioningException(
            HttpStatus.BAD_GATEWAY,
            ErrorCode.TEAMCITY_AUTOMATION_ERROR,
            "teamcity-automation-service failed: ${e.message}",
        )
}
