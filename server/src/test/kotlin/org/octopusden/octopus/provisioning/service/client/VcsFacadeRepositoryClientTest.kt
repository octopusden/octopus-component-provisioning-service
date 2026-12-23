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
import org.octopusden.octopus.vcsfacade.client.VcsFacadeClient
import org.octopusden.octopus.vcsfacade.client.common.dto.CreateRepositoryResult
import org.octopusden.octopus.vcsfacade.client.common.dto.RepositoryState
import org.octopusden.octopus.vcsfacade.client.common.dto.RepositoryStatus
import org.octopusden.octopus.vcsfacade.client.common.exception.ForbiddenException
import org.octopusden.octopus.vcsfacade.client.common.exception.InvalidContentException
import org.octopusden.octopus.vcsfacade.client.common.exception.InvalidRequestException
import org.octopusden.octopus.vcsfacade.client.common.exception.RepositoryConflictException
import org.octopusden.octopus.vcsfacade.client.common.exception.RepositoryEmptyException
import org.octopusden.octopus.vcsfacade.client.common.exception.RepositoryExistsException
import org.octopusden.octopus.vcsfacade.client.common.exception.TargetNotAllowedException
import org.octopusden.octopus.vcsfacade.client.common.exception.UnauthorizedException
import org.octopusden.octopus.vcsfacade.client.common.exception.VcsFacadeException
import org.springframework.http.HttpStatus
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.Date

class VcsFacadeRepositoryClientTest {
    private val vcsFacade = mock(VcsFacadeClient::class.java)
    private val client = VcsFacadeRepositoryClient(vcsFacade)
    private val sshUrl = "ssh://git@git.example.com/team/repo.git"
    private val content = byteArrayOf(1, 2, 3)
    private val state =
        RepositoryState(
            RepositoryStatus.PRESENT,
            marker = "marker-a",
            defaultBranch = "main",
            hasCommits = true,
            rootCommitMarker = "root-b",
        )
    private val result = CreateRepositoryResult(true, state)

    private fun createCall() = vcsFacade.createRepository(sshUrl, "m", "main", null, content)

    private fun create() = client.create(sshUrl, "m", "main", content)

    private fun failureOfCreate(e: Throwable): ProvisioningException {
        `when`(createCall()).thenThrow(e)
        return assertThrows<ProvisioningException> { create() }
    }

    private fun timeout(): RetryableException {
        val method = Request.HttpMethod.POST
        val request = Request.create(method, "https://vcs.example.com", emptyMap(), null, StandardCharsets.UTF_8, null)
        return RetryableException(-1, "timed out", method, SocketTimeoutException("Read timed out"), null as Date?, request)
    }

    @Test
    fun createReturnsTheCreatedResult() {
        `when`(createCall()).thenReturn(result)

        assertSame(result, create())
    }

    @Test
    fun createReturnsTheAlreadyAsRequestedResult() {
        val unchanged = CreateRepositoryResult(false, state)
        `when`(createCall()).thenReturn(unchanged)

        assertSame(unchanged, create())
    }

    @Test
    fun existsAnswersConflictWithTheMarkers() {
        val e = failureOfCreate(RepositoryExistsException("exists", state))

        assertEquals(HttpStatus.CONFLICT, e.status)
        assertEquals(ErrorCode.REPOSITORY_EXISTS, e.errorCode)
        assertTrue(e.message!!.contains("another description"))
        assertTrue(e.message!!.contains("marker-a"))
        assertTrue(e.message!!.contains("root-b"))
    }

    @Test
    fun existsWithoutStateStillAnswersConflict() {
        val e = failureOfCreate(RepositoryExistsException("exists"))

        assertEquals(ErrorCode.REPOSITORY_EXISTS, e.errorCode)
    }

    @Test
    fun conflictAnswersConflictWithTheState() {
        val e = failureOfCreate(RepositoryConflictException("conflict", state))

        assertEquals(HttpStatus.CONFLICT, e.status)
        assertEquals(ErrorCode.REPOSITORY_CONFLICT, e.errorCode)
        assertTrue(e.message!!.contains("marker-a"))
    }

    @Test
    fun invalidRequestAnswersUnprocessable() {
        val e = failureOfCreate(InvalidRequestException("bad url"))

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
        assertEquals("bad url", e.message)
    }

    @Test
    fun invalidContentAnswersBadGatewayWithTheMessage() {
        val e = failureOfCreate(InvalidContentException("entry '../x' escapes the root"))

        assertBadGateway(e, "entry '../x' escapes the root")
    }

    @Test
    fun emptyRepositoryAnswersBadGateway() {
        assertBadGateway(failureOfCreate(RepositoryEmptyException("empty")), "empty")
    }

    @Test
    fun serverErrorAnswersBadGateway() {
        assertBadGateway(failureOfCreate(VcsFacadeException("boom")), "boom")
    }

    @Test
    fun unauthorizedAnswersBadGatewayAsConfigurationProblem() {
        assertBadGateway(failureOfCreate(UnauthorizedException("no token")), "configuration problem")
    }

    @Test
    fun forbiddenAnswersBadGatewayAsConfigurationProblem() {
        assertBadGateway(failureOfCreate(ForbiddenException("denied")), "configuration problem")
    }

    @Test
    fun targetNotAllowedAnswersBadGatewayAsConfigurationProblem() {
        assertBadGateway(failureOfCreate(TargetNotAllowedException("team")), "provisioning credential")
    }

    @Test
    fun otherFeignFailureAnswersBadGateway() {
        assertBadGateway(failureOfCreate(mock(FeignException::class.java)), "vcs-facade failed")
    }

    @Test
    fun timeoutIsRepeatedOnceWithTheSameRequest() {
        `when`(createCall()).thenThrow(timeout()).thenReturn(result)

        assertSame(result, create())
        verify(vcsFacade, times(2)).createRepository(sshUrl, "m", "main", null, content)
    }

    @Test
    fun twoTimeoutsAnswerBadGateway() {
        `when`(createCall()).thenThrow(timeout())

        val e = assertThrows<ProvisioningException> { create() }

        assertBadGateway(e, "vcs-facade failed")
        verify(vcsFacade, times(2)).createRepository(sshUrl, "m", "main", null, content)
    }

    @Test
    fun failureAfterATimeoutIsMappedByTheTable() {
        `when`(createCall()).thenThrow(timeout()).thenThrow(RepositoryConflictException("conflict", state))

        val e = assertThrows<ProvisioningException> { create() }

        assertEquals(ErrorCode.REPOSITORY_CONFLICT, e.errorCode)
    }

    @Test
    fun otherFailureIsNotRepeated() {
        failureOfCreate(VcsFacadeException("boom"))

        verify(vcsFacade, times(1)).createRepository(sshUrl, "m", "main", null, content)
    }

    @Test
    fun getStateReturnsTheState() {
        `when`(vcsFacade.getRepositoryState(sshUrl)).thenReturn(state)

        assertSame(state, client.getState(sshUrl))
    }

    @Test
    fun getStateInvalidRequestAnswersUnprocessable() {
        `when`(vcsFacade.getRepositoryState(sshUrl)).thenThrow(InvalidRequestException("bad url"))

        val e = assertThrows<ProvisioningException> { client.getState(sshUrl) }

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
    }

    @Test
    fun getStateUnauthorizedAnswersBadGateway() {
        `when`(vcsFacade.getRepositoryState(sshUrl)).thenThrow(UnauthorizedException("no token"))

        assertBadGateway(assertThrows<ProvisioningException> { client.getState(sshUrl) }, "configuration problem")
    }

    @Test
    fun getStateServerErrorAnswersBadGateway() {
        `when`(vcsFacade.getRepositoryState(sshUrl)).thenThrow(VcsFacadeException("boom"))

        assertBadGateway(assertThrows<ProvisioningException> { client.getState(sshUrl) }, "boom")
    }

    @Test
    fun getStateTimeoutAfterTheClientsRetriesAnswersBadGateway() {
        // The retryer rethrows the raw cause; Mockito refuses a checked exception the Kotlin method does not declare.
        `when`(vcsFacade.getRepositoryState(sshUrl)).thenAnswer { throw SocketTimeoutException("Read timed out") }

        assertBadGateway(assertThrows<ProvisioningException> { client.getState(sshUrl) }, "Read timed out")
        verify(vcsFacade, times(1)).getRepositoryState(sshUrl)
    }

    private fun assertBadGateway(
        e: ProvisioningException,
        text: String,
    ) {
        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(ErrorCode.VCS_FACADE_ERROR, e.errorCode)
        assertTrue(e.message!!.contains(text), e.message)
    }
}
