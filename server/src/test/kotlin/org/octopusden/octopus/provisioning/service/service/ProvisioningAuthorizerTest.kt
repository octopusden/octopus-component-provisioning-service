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
    private val url = "ssh://git@host/GROUP/repo.git"

    private fun authorizer(
        groups: List<String> = listOf("group"),
        parentProjects: List<String> = listOf("Root"),
        canProvision: Boolean = true,
        component: ComponentDetail? = ComponentDetail("c1", "comp", canEdit = true),
    ): ProvisioningAuthorizer {
        `when`(permissionEvaluator.canProvision()).thenReturn(canProvision)
        component?.let { `when`(client.getComponent("c1", "token")).thenReturn(it) }
        val properties = ComponentProvisioningProperties(allowedTargets = AllowedTargets(groups, parentProjects))
        return ProvisioningAuthorizer(permissionEvaluator, client, properties)
    }

    private fun assertForbidden(block: () -> Unit) {
        val e = assertThrows<ProvisioningException>(block)
        assertEquals(HttpStatus.FORBIDDEN, e.status)
        assertEquals(ErrorCode.FORBIDDEN, e.errorCode)
    }

    private fun ProvisioningAuthorizer.authorize(urls: List<String> = listOf(url)) = authorize("c1", "token", { urls })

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
    fun aRepositoryGroupNotOnTheListIsForbidden() {
        assertForbidden { authorizer().authorize(listOf("ssh://git@host/OTHER/repo.git")) }
    }

    @Test
    fun oneDisallowedUrlAmongSeveralIsForbidden() {
        assertForbidden { authorizer().authorize(listOf(url, "ssh://git@host/OTHER/repo.git")) }
    }

    @Test
    fun anEmptyListAllowsNothing() {
        assertForbidden { authorizer(groups = emptyList()).authorize() }
    }

    @Test
    fun aUrlWithoutAGroupIsForbidden() {
        assertForbidden { authorizer().authorize(listOf("https://host/GROUP/repo.git", "not a url")) }
    }

    @Test
    fun aLeadingScmIsNotPartOfTheGroup() {
        val scmUrl = listOf("ssh://git@host/scm/OTHER/repo.git")
        assertForbidden { authorizer(groups = listOf("scm")).authorize(scmUrl) }
        authorizer(groups = listOf("other")).authorize(scmUrl)
    }

    @Test
    fun theGroupIsEverySegmentBeforeTheRepository() {
        val nested = listOf("ssh://git@host/team/sub/repo.git")
        assertForbidden { authorizer(groups = listOf("team")).authorize(nested) }
        authorizer(groups = listOf("team/sub")).authorize(nested)
    }

    @Test
    fun aNumberAfterTheColonIsPartOfTheGroupOnlyInTheScpForm() {
        val scp = listOf("git@host:123/team/repo.git")
        assertForbidden { authorizer(groups = listOf("team")).authorize(scp) }
        authorizer(groups = listOf("123/team")).authorize(scp)
        authorizer(groups = listOf("team")).authorize(listOf("ssh://git@host:7999/team/repo.git"))
    }

    @Test
    fun aUrlWithoutDotGitIsForbidden() {
        assertForbidden { authorizer().authorize(listOf("ssh://git@host/GROUP/repo")) }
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
    fun groupsAndParentProjectsMatchIgnoringCase() {
        val urls = listOf(url, "git@host:Group/repo.git", "ssh://git@host:7999/gROUP/r.git")
        val authorizer = authorizer(parentProjects = listOf("ROOT"))
        authorizer.authorize(urls)
        authorizer.authorizeBuildChainParent("root")
    }

    @Test
    fun allChecksPassingReturnsTheComponent() {
        val component = ComponentDetail("c1", "comp", canEdit = true)
        assertSame(component, authorizer(component = component).authorize())
    }

    @Test
    fun theUrlsAreTakenFromTheFetchedComponentAfterTheEditCheck() {
        val component = ComponentDetail("c1", "comp", canEdit = true)
        var seen: ComponentDetail? = null
        authorizer(component = component).authorize("c1", "token", {
            seen = it
            listOf(url)
        })
        assertSame(component, seen)
        var called = false
        assertForbidden {
            authorizer(component = ComponentDetail("c1", "comp", canEdit = false)).authorize("c1", "token", {
                called = true
                listOf(url)
            })
        }
        assertEquals(false, called)
    }

    @Test
    fun aMissingComponentPropagatesAsNotFound() {
        val notFound = ProvisioningException(HttpStatus.NOT_FOUND, ErrorCode.COMPONENT_NOT_FOUND, "missing")
        val authorizer = authorizer(component = null)
        `when`(client.getComponent("c1", "token")).thenThrow(notFound)
        assertEquals(ErrorCode.COMPONENT_NOT_FOUND, assertThrows<ProvisioningException> { authorizer.authorize() }.errorCode)
    }
}
