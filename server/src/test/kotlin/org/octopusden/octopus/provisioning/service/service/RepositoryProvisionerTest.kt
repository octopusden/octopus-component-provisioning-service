package org.octopusden.octopus.provisioning.service.service

import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.service.client.ArtifactoryTemplateClient
import org.octopusden.octopus.provisioning.service.client.VcsFacadeRepositoryClient
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.RepositoryInspection
import org.octopusden.octopus.provisioning.service.model.RepositoryTarget
import org.octopusden.octopus.provisioning.service.model.TemplateSelection
import org.springframework.http.HttpStatus
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RepositoryProvisionerTest {
    private val artifactory = mock(ArtifactoryTemplateClient::class.java)
    private val vcs = mock(VcsFacadeRepositoryClient::class.java)
    private val provisioner = RepositoryProvisioner(artifactory, TemplateFiller(), vcs)
    private val target = RepositoryTarget("ssh://git@git.example.com/team/repo.git", "main", false, null)
    private val selection = TemplateSelection("g:a:1", mapOf("N" to "comp"))
    private val marker = "octopus-provisioning/1 c=id-1 p=cfg@3 t=g:a:1 h=0123456789abcdef"

    private fun zip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("README.md"))
            it.write(text.toByteArray())
            it.closeEntry()
        }
        return out.toByteArray()
    }

    private fun readme(content: ByteArray): String =
        ZipFile.builder().setSeekableByteChannel(SeekableInMemoryByteChannel(content)).get().use { zipFile ->
            zipFile.getInputStream(zipFile.getEntry("README.md")).use { String(it.readBytes()) }
        }

    private fun inspection(
        state: ProvisioningState = ProvisioningState.NOT_STARTED,
        selection: TemplateSelection? = this.selection,
    ) = RepositoryInspection(state, marker = marker, selection = selection)

    /** The arguments of the single `create` call: url, marker, branch, content. */
    private fun createArguments() =
        mockingDetails(vcs)
            .invocations
            .single { it.method.name == "create" }
            .arguments
            .toList()

    @Test
    fun preparesTheFilledTemplate() {
        `when`(artifactory.download("g:a:1")).thenReturn(zip("name: \${N}"))
        assertEquals("name: comp", readme(provisioner.prepare(inspection())!!))
        verifyNoInteractions(vcs)
    }

    @Test
    fun withoutSelectionPreparesNothingWithoutCallingArtifactory() {
        assertNull(provisioner.prepare(inspection(selection = null)))
        verifyNoInteractions(artifactory)
    }

    @Test
    fun unreadableZipIsTemplateInvalid() {
        `when`(artifactory.download("g:a:1")).thenReturn("not a zip".toByteArray())
        val e = assertThrows<ProvisioningException> { provisioner.prepare(inspection()) }
        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(ErrorCode.TEMPLATE_INVALID, e.errorCode)
        assertTrue(e.message!!.startsWith("Template 'g:a:1' is not a readable zip: "))
        verifyNoInteractions(vcs)
    }

    @Test
    fun missingTemplatePropagates() {
        val failure = ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.TEMPLATE_NOT_FOUND, "missing")
        `when`(artifactory.download("g:a:1")).thenThrow(failure)
        val e = assertThrows<ProvisioningException> { provisioner.prepare(inspection()) }
        assertEquals(failure, e)
        verifyNoInteractions(vcs)
    }

    @Test
    fun createsTheRepositoryWithTheContent() {
        val content = "filled".toByteArray()
        provisioner.create(target, inspection(), content)
        val arguments = createArguments()
        assertEquals(listOf(target.url, marker, "main"), arguments.take(3))
        assertEquals("filled", String(arguments[3] as ByteArray))
        verifyNoInteractions(artifactory)
    }

    @Test
    fun inProgressSendsTheRecordedMarker() {
        provisioner.create(target, inspection(ProvisioningState.IN_PROGRESS), null)
        assertEquals(marker, createArguments()[1])
    }

    @Test
    fun withoutContentCreatesEmpty() {
        provisioner.create(target, inspection(selection = null), null)
        verify(vcs).create(target.url, marker, "main", null)
    }

    @Test
    fun createFailurePropagatesUnchanged() {
        val failure = ProvisioningException(HttpStatus.CONFLICT, ErrorCode.REPOSITORY_CONFLICT, "conflict")
        `when`(vcs.create(target.url, marker, "main", null)).thenThrow(failure)
        val e = assertThrows<ProvisioningException> { provisioner.create(target, inspection(selection = null), null) }
        assertEquals(failure, e)
    }

    @Test
    fun doneAndConflictInspectionsAreRefused() {
        for (state in listOf(ProvisioningState.DONE, ProvisioningState.CONFLICT)) {
            assertThrows<IllegalArgumentException> { provisioner.prepare(inspection(state)) }
            assertThrows<IllegalArgumentException> { provisioner.create(target, inspection(state), null) }
        }
        verifyNoInteractions(vcs)
        verifyNoInteractions(artifactory)
    }
}
