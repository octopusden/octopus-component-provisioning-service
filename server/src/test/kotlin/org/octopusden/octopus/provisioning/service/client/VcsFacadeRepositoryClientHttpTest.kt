package org.octopusden.octopus.provisioning.service.client

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.configuration.TechnicalAccountProperties
import org.octopusden.octopus.provisioning.service.configuration.VcsFacadeConfig
import org.octopusden.octopus.provisioning.service.configuration.VcsFacadeProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.vcsfacade.client.common.dto.RepositoryStatus
import org.springframework.http.HttpStatus
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets.ISO_8859_1
import java.util.Base64

/** Runs the real vcs-facade client over HTTP, as the Feign version on the classpath differs from the one it is built for. */
class VcsFacadeRepositoryClientHttpTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val sshUrl = "ssh://git@git.example.com/team/repo.git"
    private val zip = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0x7f, -1, -2, 0)
    private val basicHeader = "Basic " + Base64.getEncoder().encodeToString("svc:secret".toByteArray())
    private var method: String? = null
    private var path: String? = null
    private var query: String? = null
    private var authorization: String? = null
    private var body = ""

    @AfterEach
    fun stopServer() = server.stop(0)

    private fun client(
        status: Int,
        response: String,
    ): VcsFacadeRepositoryClient {
        server.createContext("/") { exchange ->
            method = exchange.requestMethod
            path = exchange.requestURI.path
            query = exchange.requestURI.query
            authorization = exchange.requestHeaders.getFirst("Authorization")
            body = String(exchange.requestBody.readAllBytes(), ISO_8859_1)
            val bytes = response.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val properties = VcsFacadeProperties("http://127.0.0.1:${server.address.port}")
        val account = TechnicalAccountProperties("svc", "secret")
        return VcsFacadeRepositoryClient(VcsFacadeConfig().vcsFacadeClient(properties, account))
    }

    @Test
    fun `create sends the multipart request and maps the result`() {
        val json = """{"created":true,"state":{"status":"PRESENT","marker":"m1","defaultBranch":"main","hasCommits":true}}"""

        val result = client(201, json).create(sshUrl, "m1", "main", zip)

        assertEquals("POST", method)
        assertEquals("/rest/api/2/repository", path)
        assertEquals("sshUrl=$sshUrl", query)
        assertEquals(basicHeader, authorization)
        listOf("marker", "branch", "content").forEach { assertTrue(body.contains("name=\"$it\""), "part $it in $body") }
        assertTrue(Regex("name=\"content\"; filename=").containsMatchIn(body), "content is a file part")
        assertTrue(body.contains(String(zip, ISO_8859_1)), "zip bytes in the body")
        assertTrue(body.contains("m1") && body.contains("main"))
        assertTrue(result.created)
        assertEquals(RepositoryStatus.PRESENT, result.state.status)
        assertEquals("m1", result.state.marker)
        assertEquals("main", result.state.defaultBranch)
    }

    @Test
    fun `create conflict becomes a repository-exists error with the markers`() {
        val json =
            """{"errorCode":"REPOSITORY_EXISTS","errorMessage":"exists",""" +
                """"repositoryState":{"status":"PRESENT","marker":"foreign","rootCommitMarker":"root"}}"""

        val e = assertThrows<ProvisioningException> { client(409, json).create(sshUrl, "m1", "main", zip) }

        assertEquals(HttpStatus.CONFLICT, e.status)
        assertEquals(ErrorCode.REPOSITORY_EXISTS, e.errorCode)
        assertTrue(e.message!!.contains("foreign") && e.message!!.contains("root"), e.message)
    }

    @Test
    fun `getState reads the state with the technical account`() {
        val state = client(200, """{"status":"MISSING"}""").getState(sshUrl)

        assertEquals("GET", method)
        assertEquals("/rest/api/2/repository/state", path)
        assertEquals("sshUrl=$sshUrl", query)
        assertEquals(basicHeader, authorization)
        assertEquals(RepositoryStatus.MISSING, state.status)
    }

    private fun assertNotFoundIsBadGateway(json: String) {
        val e = assertThrows<ProvisioningException> { client(404, json).getState(sshUrl) }

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(ErrorCode.VCS_FACADE_ERROR, e.errorCode)
    }

    @Test
    fun `getState of a 404 without the error shape is a bad gateway, not a missing repository`() {
        assertNotFoundIsBadGateway("""{"timestamp":"2026-01-01","status":404,"error":"Not Found","path":"/rest/api/2/repository/state"}""")
    }

    @Test
    fun `getState of a 404 with an empty body is a bad gateway`() {
        assertNotFoundIsBadGateway("")
    }

    @Test
    fun `getState of a 404 with a not-found error response is a bad gateway`() {
        assertNotFoundIsBadGateway("""{"errorCode":"NOT_FOUND","errorMessage":"provisioning is switched off"}""")
    }
}
