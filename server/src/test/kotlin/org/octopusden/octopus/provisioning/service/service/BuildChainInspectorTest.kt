package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.service.client.TeamcityAutomationClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.BuildChainInspection
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainMarkerDTO
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainState
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainStateDTO
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.OlderChainDTO
import org.springframework.http.HttpStatus
import java.util.UUID

class BuildChainInspectorTest {
    private val uuid = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val component = ComponentDetail(uuid.toString(), "comp")
    private val configuration = ProvisioningConfiguration(id = "solution", version = 4)
    private val client = mock(TeamcityAutomationClient::class.java)
    private val inspector = BuildChainInspector(client)

    private fun marker(
        componentId: UUID = uuid,
        minorVersion: String = "1.2",
        parent: String = "Root",
        configurationRef: String = "solution@4",
    ) = BuildChainMarkerDTO(componentId, minorVersion, parent, configurationRef)

    private fun answer(
        state: BuildChainState,
        marker: BuildChainMarkerDTO? = null,
        parent: String? = "Root",
        older: List<OlderChainDTO> = emptyList(),
    ) {
        `when`(client.getState(uuid, "1.2", "comp", "Root")).thenReturn(BuildChainStateDTO("Root_comp_1_2", state, parent, marker, older))
    }

    private fun inspect() = inspector.inspect(component, configuration, "Root", "1.2")

    private fun assertConflict(
        inspection: BuildChainInspection,
        vararg parts: String,
    ) {
        assertEquals(ProvisioningState.CONFLICT, inspection.state)
        parts.forEach { assertTrue(inspection.detail!!.contains(it), "'$it' in ${inspection.detail}") }
    }

    @Test
    fun anAbsentChainIsNotStarted() {
        answer(BuildChainState.ABSENT)
        assertEquals(BuildChainInspection(ProvisioningState.NOT_STARTED), inspect())
    }

    @Test
    fun anAbsentChainWithOlderChainsIsExistingNamingThem() {
        answer(BuildChainState.ABSENT, older = listOf(OlderChainDTO("Old_1", "Old"), OlderChainDTO("Old_2", "Old")))
        val inspection = inspect()
        assertEquals(ProvisioningState.EXISTING, inspection.state)
        assertTrue(inspection.detail!!.contains("'Old_1'") && inspection.detail!!.contains("'Old_2'"), inspection.detail)
    }

    @Test
    fun aCompleteChainOfThisComponentIsDone() {
        answer(BuildChainState.COMPLETE, marker())
        assertEquals(BuildChainInspection(ProvisioningState.DONE), inspect())
    }

    @Test
    fun theParentIsComparedExactly() {
        answer(BuildChainState.COMPLETE, marker(), parent = "ROOT")
        assertConflict(inspect(), "parent project is ROOT", "expected Root")
    }

    @Test
    fun anotherConfigurationVersionIsStillDone() {
        answer(BuildChainState.COMPLETE, marker(configurationRef = "solution@1"))
        assertEquals(ProvisioningState.DONE, inspect().state)
    }

    @Test
    fun aConfigurationIdWithAnAtSignIsComparedWhole() {
        val special = configuration.copy(id = "a@b")
        answer(BuildChainState.COMPLETE, marker(configurationRef = "a@b@7"))
        assertEquals(ProvisioningState.DONE, inspector.inspect(component, special, "Root", "1.2").state)
    }

    @Test
    fun anotherComponentIsAConflict() {
        val other = UUID.fromString("22222222-2222-2222-2222-222222222222")
        answer(BuildChainState.COMPLETE, marker(componentId = other))
        assertConflict(inspect(), "component is $other", "expected $uuid")
    }

    @Test
    fun anotherMinorVersionIsAConflict() {
        answer(BuildChainState.COMPLETE, marker(minorVersion = "1.1"))
        assertConflict(inspect(), "minor version is 1.1", "expected 1.2")
    }

    @Test
    fun anotherParentIsAConflict() {
        answer(BuildChainState.COMPLETE, marker(), parent = "Elsewhere")
        assertConflict(inspect(), "parent project is Elsewhere", "expected Root")
    }

    @Test
    fun aMissingParentIsAConflict() {
        answer(BuildChainState.COMPLETE, marker(), parent = null)
        assertConflict(inspect(), "parent project is null")
    }

    @Test
    fun anotherConfigurationIdIsAConflict() {
        answer(BuildChainState.COMPLETE, marker(configurationRef = "other@4"))
        assertConflict(inspect(), "configuration is other", "expected solution")
    }

    @Test
    fun anUnreadableConfigurationIsAConflictShowingTheFoundText() {
        answer(BuildChainState.COMPLETE, marker(configurationRef = "garbage"))
        assertConflict(inspect(), "configuration is garbage")
    }

    @Test
    fun everyDifferenceIsNamed() {
        answer(BuildChainState.COMPLETE, marker(minorVersion = "1.1", configurationRef = "other@4"))
        assertConflict(inspect(), "minor version is 1.1", "configuration is other")
    }

    @Test
    fun aCompleteChainWithoutAMarkerIsAConflict() {
        answer(BuildChainState.COMPLETE)
        assertConflict(inspect(), "Root_comp_1_2", "no marker")
    }

    @Test
    fun anIncompleteChainWithoutAMarkerIsAConflictSayingSo() {
        answer(BuildChainState.INCOMPLETE)
        assertConflict(inspect(), "Root_comp_1_2", "without a marker of this service")
    }

    @Test
    fun anIncompleteChainWithAMarkerIsAConflictSayingTheCreationDidNotFinish() {
        answer(BuildChainState.INCOMPLETE, marker())
        assertConflict(inspect(), "Root_comp_1_2", "did not finish")
    }

    @Test
    fun anUnknownStateIsUnknown() {
        answer(BuildChainState.UNKNOWN)
        val inspection = inspect()
        assertEquals(ProvisioningState.UNKNOWN, inspection.state)
        assertTrue(inspection.detail!!.contains("Root_comp_1_2"), inspection.detail)
    }

    @Test
    fun aFailureOfTeamcityAutomationIsUnknown() {
        `when`(client.getState(uuid, "1.2", "comp", "Root"))
            .thenThrow(ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.TEAMCITY_AUTOMATION_ERROR, "down"))
        assertEquals(BuildChainInspection(ProvisioningState.UNKNOWN, "down"), inspect())
    }

    @Test
    fun anyOtherFailurePropagates() {
        val failure = ProvisioningException(HttpStatus.CONFLICT, ErrorCode.BUILD_CHAIN_CONFLICT, "other")
        `when`(client.getState(uuid, "1.2", "comp", "Root")).thenThrow(failure)
        assertSame(failure, assertThrows<ProvisioningException> { inspect() })
        assertNull(failure.cause)
    }
}
