package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.configuration.RepositoryEntry
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateRef
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.RepositoryRequest
import org.octopusden.octopus.provisioning.service.client.dto.ComponentConfiguration
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.client.dto.VcsEntry
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpStatus

class RepositoryTargetsTest {
    private val url = "ssh://git@example.com/team/repo.git"
    private val other = "ssh://git@example.com/team/other.git"
    private val targets = RepositoryTargets(ProvisioningConfigurationService(ComponentProvisioningProperties(emptyList())))

    private fun component(vararg entries: VcsEntry) =
        ComponentDetail("id-1", "comp", configurations = listOf(ComponentConfiguration(vcsEntries = entries.toList())))

    private fun configuration(vararg entries: RepositoryEntry) = ProvisioningConfiguration("a", 1, repositories = entries.toList())

    private fun of(
        component: ComponentDetail,
        configuration: ProvisioningConfiguration = configuration(),
        request: ProvisioningRequest = ProvisioningRequest(),
    ) = targets.of(component, configuration, request)

    private fun single(
        entry: RepositoryEntry,
        request: ProvisioningRequest = ProvisioningRequest(),
    ) = of(component(VcsEntry(url, "main")), configuration(entry), request).single()

    @Test
    fun sameUrlInTwoRowsWithTheSameBranchIsOneTarget() =
        assertEquals(listOf(url), of(component(VcsEntry(url, "main"), VcsEntry(url, "main"))).map { it.url })

    @Test
    fun twoUrlsGiveTwoTargetsInOrder() {
        val result = of(component(VcsEntry(other, "dev"), VcsEntry(url, "main")))
        assertEquals(listOf(other, url), result.map { it.url })
        assertEquals(listOf("dev", "main"), result.map { it.branch })
    }

    @Test
    fun sameUrlWithDifferentBranchesIsRefused() {
        val e = assertThrows(ProvisioningException::class.java) { of(component(VcsEntry(url, "main"), VcsEntry(url, "dev"))) }
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
        assertTrue(e.message!!.contains(url))
    }

    @Test
    fun missingBranchIsRefused() {
        val e = assertThrows(ProvisioningException::class.java) { of(component(VcsEntry(url, null))) }
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
        assertTrue(e.message!!.contains(url))
    }

    @Test
    fun entryMatchedByRegexWinsOverTheDefaultEntry() {
        val matched = TemplateRef.of("g:matched:1")
        val result = single(RepositoryEntry(template = TemplateRef.of("g:default:1"))).template
        assertEquals(TemplateRef.of("g:default:1"), result)
        val target =
            of(
                component(VcsEntry(url, "main")),
                configuration(
                    RepositoryEntry(template = TemplateRef.of("g:default:1")),
                    RepositoryEntry(".*/repo\\.git", template = matched),
                ),
            ).single()
        assertEquals(matched, target.template)
    }

    @Test
    fun noMatchingEntryMeansNoTemplateAndNotUseExisting() {
        val target = of(component(VcsEntry(url, "main")), configuration(RepositoryEntry("nothing"))).single()
        assertNull(target.template)
        assertFalse(target.useExisting)
    }

    @Test
    fun fixedUseExistingIsUsed() {
        assertTrue(single(RepositoryEntry(useExisting = true)).useExisting)
    }

    @Test
    fun fixedFalseIsUsedEvenWhenTheRequestSaysTrue() {
        val request = ProvisioningRequest(repositories = listOf(RepositoryRequest(url, true)))
        assertFalse(single(RepositoryEntry(useExisting = false), request).useExisting)
    }

    @Test
    fun openUseExistingTakesTheRequestValue() {
        val request = ProvisioningRequest(repositories = listOf(RepositoryRequest(url, true)))
        assertTrue(single(RepositoryEntry(), request).useExisting)
    }

    @Test
    fun openUseExistingWithoutRequestIsFalse() = assertFalse(single(RepositoryEntry()).useExisting)

    @Test
    fun requestedRepositoryOutsideTheComponentIsRefused() {
        val request = ProvisioningRequest(repositories = listOf(RepositoryRequest(other, true)))
        val e = assertThrows(ProvisioningException::class.java) { of(component(VcsEntry(url, "main")), request = request) }
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
        assertTrue(e.message!!.contains(other))
    }
}
