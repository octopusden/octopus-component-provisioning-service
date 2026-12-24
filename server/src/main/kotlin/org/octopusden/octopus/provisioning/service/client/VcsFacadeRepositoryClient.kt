package org.octopusden.octopus.provisioning.service.client

import feign.FeignException
import feign.RetryableException
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.vcsfacade.client.VcsFacadeClient
import org.octopusden.octopus.vcsfacade.client.common.dto.CreateRepositoryResult
import org.octopusden.octopus.vcsfacade.client.common.dto.RepositoryState
import org.octopusden.octopus.vcsfacade.client.common.exception.ForbiddenException
import org.octopusden.octopus.vcsfacade.client.common.exception.InvalidContentException
import org.octopusden.octopus.vcsfacade.client.common.exception.InvalidRequestException
import org.octopusden.octopus.vcsfacade.client.common.exception.RepositoryConflictException
import org.octopusden.octopus.vcsfacade.client.common.exception.RepositoryEmptyException
import org.octopusden.octopus.vcsfacade.client.common.exception.RepositoryExistsException
import org.octopusden.octopus.vcsfacade.client.common.exception.TargetNotAllowedException
import org.octopusden.octopus.vcsfacade.client.common.exception.UnauthorizedException
import org.octopusden.octopus.vcsfacade.client.common.exception.VcsFacadeException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.io.IOException
import java.net.SocketTimeoutException

/** Reads and creates repositories through vcs-facade; its failures become [ProvisioningException]. */
@Component
class VcsFacadeRepositoryClient(
    private val vcsFacadeClient: VcsFacadeClient,
) {
    /** The state of the repository; a repository that is not there is a `MISSING` state, not a failure. */
    fun getState(sshUrl: String): RepositoryState = translateFailures { vcsFacadeClient.getRepositoryState(sshUrl) }

    /**
     * Creates the repository with [content] (a zip) pushed to [branch], or settles on what is already there.
     * A create that timed out is repeated once with the same request, as vcs-facade accepts a repeat.
     */
    fun create(
        sshUrl: String,
        marker: String,
        branch: String,
        content: ByteArray?,
    ): CreateRepositoryResult =
        translateFailures {
            try {
                createOnce(sshUrl, marker, branch, content)
            } catch (e: RetryableException) {
                if (e.cause !is SocketTimeoutException) throw e
                createOnce(sshUrl, marker, branch, content)
            }
        }

    private fun <T> translateFailures(call: () -> T): T =
        try {
            call()
        } catch (e: VcsFacadeException) {
            throw toProvisioningException(e)
        } catch (e: FeignException) {
            throw toProvisioningException(e)
        } catch (e: IOException) {
            throw toProvisioningException(e)
        }

    private fun createOnce(
        sshUrl: String,
        marker: String,
        branch: String,
        content: ByteArray?,
    ) = vcsFacadeClient.createRepository(sshUrl, marker, branch, content = content)

    private fun toProvisioningException(e: Exception): ProvisioningException =
        when (e) {
            is RepositoryExistsException ->
                ProvisioningException(HttpStatus.CONFLICT, ErrorCode.REPOSITORY_EXISTS, existsMessage(e.state))
            is RepositoryConflictException ->
                ProvisioningException(
                    HttpStatus.CONFLICT,
                    ErrorCode.REPOSITORY_CONFLICT,
                    "The repository conflicts with the request: ${e.message}" + e.state?.let { " (state: $it)" }.orEmpty(),
                )
            is InvalidRequestException ->
                ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, "${e.message}")
            is InvalidContentException -> vcsFacadeError("vcs-facade rejected the repository content: ${e.message}")
            is RepositoryEmptyException -> vcsFacadeError("vcs-facade created the repository but it stayed empty: ${e.message}")
            is UnauthorizedException ->
                vcsFacadeError("vcs-facade rejected the technical account (service configuration problem): ${e.message}")
            is ForbiddenException ->
                vcsFacadeError("vcs-facade denied the technical account (service configuration problem): ${e.message}")
            is TargetNotAllowedException ->
                vcsFacadeError("vcs-facade has no provisioning credential for the target (service configuration problem): ${e.message}")
            else -> vcsFacadeError("vcs-facade failed: ${e.message}")
        }

    private fun existsMessage(state: RepositoryState?): String {
        val markers =
            listOfNotNull(
                state?.marker?.let { "description '$it'" },
                state?.rootCommitMarker?.let { "root commit marker '$it'" },
            )
        return "The repository exists with another description" + if (markers.isEmpty()) "" else " (${markers.joinToString(", ")})"
    }

    private fun vcsFacadeError(message: String) = ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.VCS_FACADE_ERROR, message)
}
