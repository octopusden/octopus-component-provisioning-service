package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.configuration.RepositoryEntry
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.RepositoryRequest
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpStatus

class RequestFieldCheckerTest {
    private val checker = RequestFieldChecker(ProvisioningConfigurationService(ComponentProvisioningProperties()))
    private val url = "ssh://git@git.example.com/team/repo.git"

    private fun configuration(
        useExisting: Boolean? = null,
        buildChain: BuildChain = BuildChain(),
    ) = ProvisioningConfiguration(
        id = "cfg",
        version = 1,
        repositories = listOf(RepositoryEntry(urlRegex = ".*/team/.*", useExisting = useExisting)),
        buildChain = buildChain,
    )

    private fun repositories(useExisting: Boolean?) = ProvisioningRequest(repositories = listOf(RepositoryRequest(url, useExisting)))

    private fun assertInvalid(
        field: String,
        configuration: ProvisioningConfiguration,
        request: ProvisioningRequest,
    ) {
        val e = assertThrows<ProvisioningException> { checker.check(configuration, request) }
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
        assertTrue(e.message!!.contains(field))
    }

    @Test
    fun aDifferentUseExistingForAFixedEntryIsInvalid() {
        assertInvalid("useExisting", configuration(useExisting = false), repositories(true))
    }

    @Test
    fun aDifferentParentProjectIdIsInvalid() {
        val request = ProvisioningRequest(buildChain = BuildChainRequest(parentProjectId = "Other"))
        assertInvalid("parentProjectId", configuration(buildChain = BuildChain(parentProjectId = "Root")), request)
    }

    @Test
    fun aDifferentMinorVersionIsInvalid() {
        val request = ProvisioningRequest(buildChain = BuildChainRequest(minorVersion = "2.0"))
        assertInvalid("minorVersion", configuration(buildChain = BuildChain(minorVersion = "1.0")), request)
    }

    @Test
    fun anOmittedFixedFieldIsFine() {
        val configuration = configuration(useExisting = true, buildChain = BuildChain("Root", "1.0"))
        assertDoesNotThrow { checker.check(configuration, repositories(null)) }
        assertDoesNotThrow { checker.check(configuration, ProvisioningRequest(buildChain = BuildChainRequest())) }
    }

    @Test
    fun anEqualValueIsFine() {
        val configuration = configuration(useExisting = true, buildChain = BuildChain("Root", "1.0"))
        assertDoesNotThrow { checker.check(configuration, repositories(true)) }
        assertDoesNotThrow { checker.check(configuration, ProvisioningRequest(buildChain = BuildChainRequest("Root", "1.0"))) }
    }

    @Test
    fun anOpenFieldTakesAnyValue() {
        assertDoesNotThrow { checker.check(configuration(), repositories(true)) }
        val request = ProvisioningRequest(buildChain = BuildChainRequest("Other", "2.0"))
        assertDoesNotThrow { checker.check(configuration(buildChain = BuildChain()), request) }
    }

    @Test
    fun aRepositoryMatchingNoEntryIsFine() {
        val request = ProvisioningRequest(repositories = listOf(RepositoryRequest("ssh://git@git.example.com/other/repo.git", true)))
        assertDoesNotThrow { checker.check(configuration(useExisting = false), request) }
    }
}
