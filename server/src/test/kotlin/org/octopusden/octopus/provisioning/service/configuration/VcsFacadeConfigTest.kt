package org.octopusden.octopus.provisioning.service.configuration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class VcsFacadeConfigTest {
    private val parameters =
        VcsFacadeConfig().vcsFacadeParameters(
            VcsFacadeProperties("https://vcs-facade.example.com"),
            TechnicalAccountProperties("user", "password"),
        )

    @Test
    fun usesTheConfiguredUrl() {
        assertEquals("https://vcs-facade.example.com", parameters.getApiUrl())
    }

    @Test
    fun sendsTheTechnicalAccountAsBasicCredentials() {
        assertEquals("user:password", parameters.getBasicCredentials())
        assertNull(parameters.getBearerToken())
    }

    @Test
    fun retriesReadsForAMinute() {
        assertEquals(60_000, parameters.getTimeRetryInMillis())
    }
}
