package org.octopusden.octopus.provisioning.service.client

import feign.FeignException
import feign.Request
import feign.RetryableException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.teamcityautomationservice.client.TeamcityAutomationServiceClient
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainDTO
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainState
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainStateDTO
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.ConflictReason
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.CreateBuildChainRequest
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.AlreadyExistsException
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.ForbiddenException
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.PartiallyCreatedException
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.UnsupportedComponentException
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.UpstreamException
import org.octopusden.octopus.teamcityautomationservice.client.common.exception.ValidationException
import org.springframework.http.HttpStatus
import java.net.SocketTimeoutException
import java.util.UUID

class TeamcityAutomationClientTest {
    private val upstream = mock(TeamcityAutomationServiceClient::class.java)
    private val client = TeamcityAutomationClient(upstream)
    private val componentId = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val request =
        CreateBuildChainRequest(
            parentProjectId = "Parent",
            component = "comp",
            minorVersion = "1.2",
            componentId = componentId,
            provisioningConfiguration = "solution@3",
        )
    private val chain = BuildChainDTO("Parent_comp_1_2", "compile", null, null, "release")
    private val state = BuildChainStateDTO("Parent_comp_1_2", BuildChainState.ABSENT)

    private fun failureOfCreate(e: Throwable): ProvisioningException {
        `when`(upstream.createBuildChain(request)).thenThrow(e)
        return assertThrows<ProvisioningException> { client.create(request) }
    }

    private fun assertBadGateway(
        e: ProvisioningException,
        text: String,
    ) {
        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(ErrorCode.TEAMCITY_AUTOMATION_ERROR, e.errorCode)
        assertTrue(e.message!!.contains(text), e.message)
    }

    @Test
    fun createReturnsTheChain() {
        `when`(upstream.createBuildChain(request)).thenReturn(chain)

        assertSame(chain, client.create(request))
    }

    @Test
    fun getStateReturnsTheState() {
        `when`(upstream.getBuildChainState(componentId, "1.2", "comp", "Parent")).thenReturn(state)

        assertSame(state, client.getState(componentId, "1.2", "comp", "Parent"))
    }

    @Test
    fun getStateFailureAnswersBadGateway() {
        `when`(upstream.getBuildChainState(componentId, "1.2", "comp", "Parent")).thenThrow(ValidationException("bad"))

        val e = assertThrows<ProvisioningException> { client.getState(componentId, "1.2", "comp", "Parent") }

        assertBadGateway(e, "bad")
    }

    @Test
    fun alreadyExistsAnswersConflictWithProjectAndReason() {
        val e = failureOfCreate(AlreadyExistsException("taken", "Parent_comp_1_2", ConflictReason.FIXED_ID_TAKEN))

        assertEquals(HttpStatus.CONFLICT, e.status)
        assertEquals(ErrorCode.BUILD_CHAIN_CONFLICT, e.errorCode)
        assertTrue(e.message!!.contains("Parent_comp_1_2"), e.message)
        assertTrue(e.message!!.contains("FIXED_ID_TAKEN"), e.message)
    }

    @Test
    fun alreadyExistsWithoutReasonStillAnswersConflict() {
        val e = failureOfCreate(AlreadyExistsException("taken", "Parent_comp_1_2"))

        assertEquals(ErrorCode.BUILD_CHAIN_CONFLICT, e.errorCode)
        assertTrue(e.message!!.contains("Parent_comp_1_2"), e.message)
    }

    @Test
    fun forbiddenAnswersBadGateway() {
        assertBadGateway(failureOfCreate(ForbiddenException("denied")), "denied")
    }

    @Test
    fun validationAnswersBadGateway() {
        assertBadGateway(failureOfCreate(ValidationException("bad")), "bad")
    }

    @Test
    fun unsupportedComponentAnswersUnprocessableEntityWithItsMessage() {
        val e = failureOfCreate(UnsupportedComponentException("no build system", null))

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
        assertEquals("no build system", e.message)
    }

    @Test
    fun readTimeoutAnswersBadGatewayAndTheCreateIsCalledOnce() {
        val feignRequest = Request.create(Request.HttpMethod.POST, "http://localhost/rest/api/1/build-chains", emptyMap(), null, null, null)
        val cause = SocketTimeoutException("Read timed out")
        val timeout = RetryableException(-1, "Read timed out", Request.HttpMethod.POST, cause, null as Long?, feignRequest)

        assertBadGateway(failureOfCreate(timeout), "Read timed out")
        verify(upstream, times(1)).createBuildChain(request)
    }

    @Test
    fun partiallyCreatedAnswersBadGatewayWithTheProject() {
        val e = failureOfCreate(PartiallyCreatedException("stopped", "Parent_comp_1_2", listOf("a")))

        assertBadGateway(e, "Parent_comp_1_2")
    }

    @Test
    fun upstreamAnswersBadGateway() {
        assertBadGateway(failureOfCreate(UpstreamException("teamcity down")), "teamcity down")
    }

    @Test
    fun feignFailureAnswersBadGateway() {
        assertBadGateway(failureOfCreate(mock(FeignException::class.java)), "teamcity-automation-service failed")
    }

    @Test
    fun unknownErrorCodeAnswersBadGateway() {
        assertBadGateway(failureOfCreate(IllegalStateException("other")), "other")
    }

    @Test
    fun failedCreateIsNotRepeated() {
        failureOfCreate(UpstreamException("teamcity down"))

        verify(upstream, times(1)).createBuildChain(request)
    }
}
