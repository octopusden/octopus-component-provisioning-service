package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.client.ComponentsRegistryClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.configuration.AllowedTargets
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.security.ProvisioningPermissionEvaluator
import org.springframework.http.HttpStatus

class ProvisioningAuthorizerTest {
    private val permissionEvaluator = mock(ProvisioningPermissionEvaluator::class.java)
    private val client = mock(ComponentsRegistryClient::class.java)

    private fun authorizer(
        parentProjects: List<String> = listOf("Root"),
        canProvision: Boolean = true,
        component: ComponentDetail? = ComponentDetail("c1", "comp", canEdit = true),
    ): ProvisioningAuthorizer {
        `when`(permissionEvaluator.canProvision()).thenReturn(canProvision)
        component?.let { `when`(client.getComponent("c1", "token")).thenReturn(it) }
        val properties = ComponentProvisioningProperties(allowedTargets = AllowedTargets(parentProjects))
        return ProvisioningAuthorizer(permissionEvaluator, client, properties)
    }

    private fun assertForbidden(block: () -> Unit) {
        val e = assertThrows<ProvisioningException>(block)
        assertEquals(HttpStatus.FORBIDDEN, e.status)
        assertEquals(ErrorCode.FORBIDDEN, e.errorCode)
    }

    private fun ProvisioningAuthorizer.authorize() = authorize("c1", "token")

    @Test
    fun withoutThePermissionNothingIsCalledOnTheRegistry() {
        assertForbidden { authorizer(canProvision = false).authorize() }
        verifyNoInteractions(client)
    }

    @Test
    fun aCallerWhoCannotEditTheComponentIsForbidden() {
        assertForbidden { authorizer(component = ComponentDetail("c1", "comp", canEdit = false)).authorize() }
    }

    @Test
    fun aMissingCanEditCountsAsFalse() {
        assertForbidden { authorizer(component = ComponentDetail("c1", "comp", canEdit = null)).authorize() }
    }

    @Test
    fun aParentProjectNotOnTheListIsForbidden() {
        assertForbidden { authorizer().authorizeBuildChainParent("Other") }
        assertForbidden { authorizer(parentProjects = emptyList()).authorizeBuildChainParent("Root") }
    }

    @Test
    fun aParentProjectOnTheListIsAllowed() {
        authorizer().authorizeBuildChainParent("Root")
    }

    @Test
    fun authorizeDoesNotCheckAParentProject() {
        authorizer(parentProjects = emptyList()).authorize()
    }

    @Test
    fun parentProjectsAreComparedExactly() {
        assertForbidden { authorizer(parentProjects = listOf("ROOT")).authorizeBuildChainParent("root") }
    }

    @Test
    fun allChecksPassingReturnsTheComponent() {
        val component = ComponentDetail("c1", "comp", canEdit = true)
        assertSame(component, authorizer(component = component).authorize())
    }

    @Test
    fun aMissingComponentPropagatesAsNotFound() {
        val notFound = ProvisioningException(HttpStatus.NOT_FOUND, ErrorCode.COMPONENT_NOT_FOUND, "missing")
        val authorizer = authorizer(component = null)
        `when`(client.getComponent("c1", "token")).thenThrow(notFound)
        assertEquals(ErrorCode.COMPONENT_NOT_FOUND, assertThrows<ProvisioningException> { authorizer.authorize() }.errorCode)
    }
}
