package org.octopusden.octopus.provisioning.service.client

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.configuration.TeamcityAutomationConfig
import org.octopusden.octopus.provisioning.service.configuration.TeamcityAutomationServiceProperties
import org.octopusden.octopus.provisioning.service.configuration.TechnicalAccountProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainMarkerDTO
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.BuildChainState
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.CreateBuildChainRequest
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.OlderChainDTO
import org.octopusden.octopus.teamcityautomationservice.client.impl.ClassicTeamcityAutomationServiceClient
import org.springframework.http.HttpStatus
import java.net.InetSocketAddress
import java.util.Base64
import java.util.UUID

/** Runs the real teamcity-automation client over HTTP, to check what it sends and how it decodes the answers. */
class TeamcityAutomationClientHttpTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val componentId = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val basicHeader = "Basic " + Base64.getEncoder().encodeToString("svc:secret".toByteArray())
    private val request =
        CreateBuildChainRequest(
            parentProjectId = "Parent",
            component = "comp",
            minorVersion = "1.2",
            componentId = componentId,
            provisioningConfiguration = "solution@3",
        )
    private var method: String? = null
    private var path: String? = null
    private var query: String? = null
    private var authorization: String? = null
    private var requests = 0

    @AfterEach
    fun stopServer() = server.stop(0)

    private fun client(
        status: Int,
        response: String,
    ): TeamcityAutomationClient {
        server.createContext("/") { exchange ->
            requests++
            method = exchange.requestMethod
            path = exchange.requestURI.path
            query = exchange.requestURI.query
            authorization = exchange.requestHeaders.getFirst("Authorization")
            exchange.requestBody.readAllBytes()
            val bytes = response.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val properties = TeamcityAutomationServiceProperties("http://127.0.0.1:${server.address.port}")
        val provider = TeamcityAutomationConfig().teamcityAutomationParameters(properties, TechnicalAccountProperties("svc", "secret"))
        return TeamcityAutomationClient(ClassicTeamcityAutomationServiceClient(provider))
    }

    private fun failureOfCreate(
        status: Int,
        json: String,
    ): ProvisioningException {
        val e = assertThrows<ProvisioningException> { client(status, json).create(request) }
        assertEquals(1, requests, "a failed create is sent once")
        return e
    }

    @Test
    fun `getState reads the state with the technical account`() {
        val state = client(200, """{"projectId":"Parent_comp_1_2","state":"ABSENT"}""").getState(componentId, "1.2", "comp", "Parent")

        assertEquals("GET", method)
        assertEquals("/rest/api/1/build-chains/$componentId/1.2", path)
        assertTrue(query!!.split("&").containsAll(listOf("component=comp", "parentProjectId=Parent")), query)
        assertEquals(basicHeader, authorization)
        assertEquals("Parent_comp_1_2", state.projectId)
        assertEquals(BuildChainState.ABSENT, state.state)
    }

    @Test
    fun `getState decodes a complete chain with its parent and marker`() {
        val json =
            """{"projectId":"Parent_comp_1_2","state":"COMPLETE","parentProjectId":"Parent",""" +
                """"marker":{"componentId":"$componentId","minorVersion":"1.2","parentProjectId":"Parent",""" +
                """"provisioningConfiguration":"solution@3"}}"""

        val state = client(200, json).getState(componentId, "1.2", "comp", "Parent")

        assertEquals(BuildChainState.COMPLETE, state.state)
        assertEquals("Parent", state.parentProjectId)
        assertEquals(BuildChainMarkerDTO(componentId, "1.2", "Parent", "solution@3"), state.marker)
        assertTrue(state.olderChains.isEmpty())
    }

    @Test
    fun `getState decodes the older chains of an absent chain`() {
        val json =
            """{"projectId":"Parent_comp_1_2","state":"ABSENT",""" +
                """"olderChains":[{"projectId":"Old_comp_1_1","parentProjectId":"Old"}]}"""

        val state = client(200, json).getState(componentId, "1.2", "comp", "Parent")

        assertEquals(BuildChainState.ABSENT, state.state)
        assertEquals(listOf(OlderChainDTO("Old_comp_1_1", "Old")), state.olderChains)
    }

    @Test
    fun `create posts the request with the technical account and decodes the chain`() {
        val json = """{"projectId":"Parent_comp_1_2","compileBuildTypeId":"compile","releaseBuildTypeId":"release"}"""

        val chain = client(201, json).create(request)

        assertEquals("POST", method)
        assertEquals("/rest/api/1/build-chains", path)
        assertEquals(basicHeader, authorization)
        assertEquals("Parent_comp_1_2", chain.projectId)
        assertEquals("compile", chain.compileBuildTypeId)
        assertEquals("release", chain.releaseBuildTypeId)
    }

    @Test
    fun `an already-exists answer becomes a build chain conflict`() {
        val json = """{"errorCode":"ALREADY_EXISTS","errorMessage":"taken","projectId":"Other_project","reason":"FIXED_ID_TAKEN"}"""

        val e = failureOfCreate(409, json)

        assertEquals(HttpStatus.CONFLICT, e.status)
        assertEquals(ErrorCode.BUILD_CHAIN_CONFLICT, e.errorCode)
        assertTrue(e.message!!.contains("Other_project") && e.message!!.contains("FIXED_ID_TAKEN"), e.message)
    }

    @Test
    fun `a partially-created answer becomes a bad gateway`() {
        val json = """{"errorCode":"PARTIALLY_CREATED","errorMessage":"stopped","projectId":"Parent_comp_1_2","buildTypeIds":["a"]}"""

        val e = failureOfCreate(502, json)

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(ErrorCode.TEAMCITY_AUTOMATION_ERROR, e.errorCode)
        assertTrue(e.message!!.contains("Parent_comp_1_2"), e.message)
    }

    @Test
    fun `a forbidden answer becomes a bad gateway`() {
        val e = failureOfCreate(403, """{"errorCode":"FORBIDDEN","errorMessage":"denied"}""")

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(ErrorCode.TEAMCITY_AUTOMATION_ERROR, e.errorCode)
        assertTrue(e.message!!.contains("denied"), e.message)
    }

    @Test
    fun `an unsupported-component answer becomes an invalid request`() {
        val e = failureOfCreate(422, """{"errorCode":"UNSUPPORTED_COMPONENT","errorMessage":"no build system"}""")

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
        assertEquals("no build system", e.message)
    }

    @Test
    fun `a gateway timeout with an HTML body becomes a bad gateway`() {
        val e = failureOfCreate(504, "<html><body>504 Gateway Time-out</body></html>")

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(ErrorCode.TEAMCITY_AUTOMATION_ERROR, e.errorCode)
    }

    @Test
    fun `a gateway timeout with a JSON body of another shape becomes a bad gateway`() {
        val e = failureOfCreate(504, """{"status":504,"error":"Gateway Timeout"}""")

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(ErrorCode.TEAMCITY_AUTOMATION_ERROR, e.errorCode)
    }
}
