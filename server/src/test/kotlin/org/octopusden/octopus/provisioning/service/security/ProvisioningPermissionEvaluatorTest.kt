package org.octopusden.octopus.provisioning.service.security

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.octopusden.cloud.commons.security.SecurityService
import org.octopusden.cloud.commons.security.config.SecurityProperties
import org.springframework.security.authentication.TestingAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder

class ProvisioningPermissionEvaluatorTest {
    private val evaluator =
        ProvisioningPermissionEvaluator(
            SecurityService(SecurityProperties(mapOf("ROLE_EDITOR" to setOf("PROVISION_COMPONENTS"), "ROLE_READER" to setOf("OTHER")))),
        )

    @AfterEach
    fun clearAuthentication() = SecurityContextHolder.clearContext()

    private fun callerWith(vararg authorities: String) {
        SecurityContextHolder.getContext().authentication = TestingAuthenticationToken("alice", "n/a", *authorities)
    }

    @Test
    fun aRoleMappedToThePermissionMayProvision() {
        callerWith("ROLE_EDITOR")
        assertTrue(evaluator.canProvision())
    }

    @Test
    fun anotherRoleMayNot() {
        callerWith("ROLE_READER")
        assertFalse(evaluator.canProvision())
    }

    @Test
    fun noAuthenticationMayNot() {
        assertFalse(evaluator.canProvision())
    }
}
