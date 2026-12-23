package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class RequestFieldChecker(
    private val configurationService: ProvisioningConfigurationService,
    properties: ComponentProvisioningProperties,
) {
    private val buildChainEnabled = properties.buildChain.enabled
    private val minorVersionFormat = Regex("[A-Za-z0-9.]+")

    /**
     * Checks that [request] gives no fixed field of [configuration] a different value: the `useExisting` of a
     * repository, and the build chain `parentProjectId`, `minorVersion`, `createRcForce` and `createChecklist`.
     * A fixed field may be omitted. While the build chain step is enabled, an open build chain field must be given, and
     * a blank string does not count as given. While it is enabled, a
     * requested `minorVersion` may contain only letters, digits and dots.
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
        val given = request.buildChain ?: BuildChainRequest()
        val fixed = configuration.buildChain
        checkBuildChain("parentProjectId", fixed.parentProjectId, given.parentProjectId)
        checkBuildChain("minorVersion", fixed.minorVersion, given.minorVersion)
        checkMinorVersionFormat(fixed.minorVersion, given.minorVersion)
        checkBuildChain("createRcForce", fixed.createRcForce, given.createRcForce)
        checkBuildChain("createChecklist", fixed.createChecklist, given.createChecklist)
    }

    private fun checkBuildChain(
        field: String,
        fixed: Any?,
        given: Any?,
    ) {
        if (fixed != null && given != null && given != fixed) invalid("Build chain $field is fixed to '$fixed'")
        if (fixed == null && buildChainEnabled && isMissing(given)) invalid("Build chain $field is open and must be given")
    }

    // teamcity-automation answers any other minor version with a 400, which is the caller's mistake
    private fun checkMinorVersionFormat(
        fixed: String?,
        given: String?,
    ) {
        if (!buildChainEnabled || fixed != null || given.isNullOrBlank()) return
        if (!minorVersionFormat.matches(given)) {
            invalid("Build chain minorVersion '$given' may contain only letters, digits and dots")
        }
    }

    private fun isMissing(given: Any?) = given == null || (given is String && given.isBlank())

    private fun invalid(message: String): Nothing =
        throw ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, message)
}
