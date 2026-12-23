package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateRef
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateSpec
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateValue
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.service.client.VcsFacadeRepositoryClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.ProvisioningMarker
import org.octopusden.octopus.provisioning.service.model.RepositoryInspection
import org.octopusden.octopus.provisioning.service.model.RepositoryTarget
import org.octopusden.octopus.provisioning.service.model.TemplateSelection
import org.octopusden.octopus.vcsfacade.client.common.dto.RepositoryState
import org.octopusden.octopus.vcsfacade.client.common.dto.RepositoryStatus
import org.springframework.http.HttpStatus

class RepositoryInspectorTest {
    private val vcs = mock(VcsFacadeRepositoryClient::class.java)
    private val inspector = RepositoryInspector(vcs, TemplateSelector())
    private val url = "ssh://git@git.example.com/team/repo.git"
    private val component = ComponentDetail("id-1", "comp", labels = setOf("helm"))
    private val configuration = ProvisioningConfiguration(id = "cfg", version = 3)
    private val template = TemplateRef(gav = "g:a:1", parameters = mapOf("N" to TemplateValue.COMPONENT_NAME))
    private val selection = TemplateSelection("g:a:1", mapOf("N" to "comp"))

    private fun target(
        branch: String = "main",
        template: TemplateRef? = this.template,
        useExisting: Boolean = false,
    ) = RepositoryTarget(url, branch, useExisting, template)

    private fun marker(
        selection: TemplateSelection? = this.selection,
        branch: String = "main",
        componentId: String = "id-1",
        version: Int = 3,
    ) = ProvisioningMarker.of(componentId, "cfg", version, branch, selection).format()

    private fun present(
        marker: String?,
        hasCommits: Boolean = false,
        rootCommitMarker: String? = null,
        defaultBranch: String? = null,
    ) {
        `when`(vcs.getState(url)).thenReturn(
            RepositoryState(RepositoryStatus.PRESENT, marker, defaultBranch, hasCommits, rootCommitMarker),
        )
    }

    private fun unfinished(
        marker: String,
        defaultBranch: String? = null,
    ) = present(marker, defaultBranch = defaultBranch)

    private fun inspect(target: RepositoryTarget = target()) = inspector.inspect(target, component, configuration)

    private fun assertConflict(
        errorCode: ErrorCode,
        target: RepositoryTarget = target(),
    ): RepositoryInspection {
        val result = inspect(target)
        assertEquals(ProvisioningState.CONFLICT, result.state)
        assertEquals(errorCode, result.errorCode)
        return result
    }

    @Test
    fun useExistingIsExistingWithoutCallingVcsFacade() {
        assertEquals(ProvisioningState.EXISTING, inspect(target(useExisting = true)).state)
        verifyNoInteractions(vcs)
    }

    @Test
    fun confirmExistsOfAMissingRepositoryIsInvalidAndNamesTheUrl() {
        `when`(vcs.getState(url)).thenReturn(RepositoryState(RepositoryStatus.MISSING))
        val e = assertThrows<ProvisioningException> { inspector.confirmExists(target(useExisting = true)) }
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
        assertTrue(e.message!!.contains(url), e.message)
    }

    @Test
    fun confirmExistsOfAPresentRepositoryIsExistingWhateverItsMarker() {
        present(null, hasCommits = true, rootCommitMarker = "foreign")
        assertEquals(ProvisioningState.EXISTING, inspector.confirmExists(target(useExisting = true)).state)
        present(marker())
        assertEquals(ProvisioningState.EXISTING, inspector.confirmExists(target(useExisting = true)).state)
    }

    @Test
    fun confirmExistsOfAnUnreadableRepositoryIsUnknown() {
        `when`(vcs.getState(url)).thenThrow(ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.VCS_FACADE_ERROR, "down"))
        val result = inspector.confirmExists(target(useExisting = true))
        assertEquals(ProvisioningState.UNKNOWN, result.state)
        assertEquals("down", result.detail)
    }

    @Test
    fun confirmExistsLetsOtherFailuresPropagate() {
        val invalid = ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, "bad url")
        `when`(vcs.getState(url)).thenThrow(invalid)
        assertEquals(invalid, assertThrows<ProvisioningException> { inspector.confirmExists(target(useExisting = true)) })
    }

    @Test
    fun missingIsNotStartedWithMarkerAndSelection() {
        `when`(vcs.getState(url)).thenReturn(RepositoryState(RepositoryStatus.MISSING))
        val result = inspect()
        assertEquals(ProvisioningState.NOT_STARTED, result.state)
        assertEquals(marker(), result.marker)
        assertEquals(selection, result.selection)
        assertNull(result.errorCode)
    }

    @Test
    fun missingWithoutTemplateHasNoTemplateInMarker() {
        `when`(vcs.getState(url)).thenReturn(RepositoryState(RepositoryStatus.MISSING))
        val result = inspect(target(template = null))
        assertEquals(ProvisioningState.NOT_STARTED, result.state)
        assertEquals(marker(selection = null), result.marker)
        assertTrue(result.marker!!.contains(" t=- "))
        assertNull(result.selection)
    }

    @Test
    fun finishedIsDoneEvenWhenTheConfigurationChanged() {
        val recorded = marker()
        present(recorded, hasCommits = true, rootCommitMarker = recorded)
        val selector = mock(TemplateSelector::class.java)
        val changed = target(branch = "other", template = TemplateRef.of("g:other:2"))
        val result = RepositoryInspector(vcs, selector).inspect(changed, component.copy(labels = setOf("x")), configuration)
        assertEquals(ProvisioningState.DONE, result.state)
        verifyNoInteractions(selector)
    }

    @Test
    fun emptyRepositoryWithoutTemplateIsDoneWithoutComparing() {
        present(marker(selection = null, branch = "old"), defaultBranch = "master")
        val selector = mock(TemplateSelector::class.java)
        val result = RepositoryInspector(vcs, selector).inspect(target(), component, configuration)
        assertEquals(ProvisioningState.DONE, result.state)
        verifyNoInteractions(selector)
    }

    @Test
    fun emptyRepositoryWithRecordedTemplateIsStillComparedOnTheBranch() {
        unfinished(marker(), defaultBranch = "master")
        assertConflict(ErrorCode.REPOSITORY_CONFLICT)
    }

    @Test
    fun noDescriptionIsConflictNamingTheRootCommitMarker() {
        present(null, hasCommits = true, rootCommitMarker = "root-x")
        val result = assertConflict(ErrorCode.REPOSITORY_EXISTS)
        assertTrue(result.detail!!.contains("no description"))
        assertTrue(result.detail.contains("root-x"))
    }

    @Test
    fun foreignDescriptionIsConflict() {
        present("my own repository")
        val result = assertConflict(ErrorCode.REPOSITORY_EXISTS)
        assertTrue(result.detail!!.contains("my own repository"))
    }

    @Test
    fun markerOfAnotherComponentIsConflict() {
        present(marker(componentId = "id-2"))
        assertConflict(ErrorCode.REPOSITORY_EXISTS)
    }

    @Test
    fun copiedHistoryIsConflict() {
        val recorded = marker()
        present(recorded, hasCommits = true, rootCommitMarker = marker(componentId = "id-2"))
        val result = assertConflict(ErrorCode.REPOSITORY_EXISTS)
        assertTrue(result.detail!!.contains(recorded))
    }

    @Test
    fun pushIntoUnfinishedRepositoryIsConflict() {
        present(marker(), hasCommits = true, rootCommitMarker = null)
        assertConflict(ErrorCode.REPOSITORY_EXISTS)
    }

    @Test
    fun unfinishedAndUnchangedIsInProgressWithTheRecordedMarker() {
        val recorded = marker()
        unfinished(recorded)
        val result = inspect()
        assertEquals(ProvisioningState.IN_PROGRESS, result.state)
        assertEquals(recorded, result.marker)
        assertEquals(selection, result.selection)
    }

    @Test
    fun differentConfigurationVersionIsStillInProgress() {
        val recorded = marker(version = 2)
        unfinished(recorded)
        val result = inspect()
        assertEquals(ProvisioningState.IN_PROGRESS, result.state)
        assertEquals(recorded, result.marker)
    }

    @Test
    fun changedBranchIsConflict() {
        unfinished(marker(branch = "old"))
        val result = assertConflict(ErrorCode.REPOSITORY_CONFLICT)
        assertTrue(result.detail!!.contains("nothing is pushed"))
    }

    @Test
    fun changedTemplateIsConflict() {
        unfinished(marker(TemplateSelection("g:helm:1", emptyMap())))
        val byLabel = TemplateRef(byLabel = mapOf("helm" to TemplateSpec("g:helm:2"), "ansible" to TemplateSpec("g:ansible:1")))
        assertConflict(ErrorCode.REPOSITORY_CONFLICT, target(template = byLabel))
    }

    @Test
    fun changedParameterValueIsConflict() {
        unfinished(marker(TemplateSelection("g:a:1", mapOf("N" to "old-name"))))
        assertConflict(ErrorCode.REPOSITORY_CONFLICT)
    }

    @Test
    fun unfinishedWithoutMatchingLabelsPropagatesTheSelectorFailure() {
        unfinished(marker())
        val byLabel = TemplateRef(byLabel = mapOf("ansible" to TemplateSpec("g:ansible:1")))
        val e = assertThrows<ProvisioningException> { inspect(target(template = byLabel)) }
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
    }

    @Test
    fun differentDefaultBranchIsConflict() {
        unfinished(marker(), defaultBranch = "master")
        val result = assertConflict(ErrorCode.REPOSITORY_CONFLICT)
        assertTrue(result.detail!!.contains("master"))
    }

    @Test
    fun missingDefaultBranchIsNotAMismatch() {
        unfinished(marker(), defaultBranch = null)
        assertEquals(ProvisioningState.IN_PROGRESS, inspect().state)
    }

    @Test
    fun equalDefaultBranchIsFine() {
        unfinished(marker(), defaultBranch = "main")
        assertEquals(ProvisioningState.IN_PROGRESS, inspect().state)
    }

    @Test
    fun vcsFacadeReadFailureIsUnknownWithDetail() {
        val failure = ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.VCS_FACADE_ERROR, "vcs-facade failed: boom")
        `when`(vcs.getState(url)).thenThrow(failure)
        val result = inspect()
        assertEquals(ProvisioningState.UNKNOWN, result.state)
        assertEquals("vcs-facade failed: boom", result.detail)
    }

    @Test
    fun invalidRequestFromTheReadPropagates() {
        val failure = ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, "bad url")
        `when`(vcs.getState(url)).thenThrow(failure)
        val e = assertThrows<ProvisioningException> { inspect() }
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
    }
}
