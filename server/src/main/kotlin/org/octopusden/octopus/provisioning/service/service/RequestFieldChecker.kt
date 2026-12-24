package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class RequestFieldChecker(
    private val configurationService: ProvisioningConfigurationService,
) {
    /**
     * Checks that [request] gives no fixed field of [configuration] a different value: the `useExisting` of a
     * repository, and the build chain `parentProjectId` and `minorVersion`. A fixed field may be omitted.
     *
     * @throws ProvisioningException with [ErrorCode.INVALID_REQUEST] naming the field
     */
    fun check(
        configuration: ProvisioningConfiguration,
        request: ProvisioningRequest,
    ) {
        request.repositories.forEach { repository ->
            val fixed = configurationService.findEntry(repository.url, configuration.repositories)?.useExisting
            if (repository.useExisting != null && fixed != null && repository.useExisting != fixed) {
                invalid("useExisting of repository ${repository.url} is fixed to $fixed")
            }
        }
        checkBuildChain("parentProjectId", configuration.buildChain?.parentProjectId, request.buildChain?.parentProjectId)
        checkBuildChain("minorVersion", configuration.buildChain?.minorVersion, request.buildChain?.minorVersion)
    }

    private fun checkBuildChain(
        field: String,
        fixed: String?,
        given: String?,
    ) {
        if (fixed != null && given != null && given != fixed) invalid("Build chain $field is fixed to '$fixed'")
    }

    private fun invalid(message: String): Nothing =
        throw ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, message)
}
