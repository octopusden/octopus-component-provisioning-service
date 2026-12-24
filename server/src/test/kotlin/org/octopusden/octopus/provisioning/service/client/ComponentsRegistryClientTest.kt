package org.octopusden.octopus.provisioning.service.client

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.octopusden.octopus.provisioning.common.dto.configuration.Origin
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.client.dto.ComponentOrigin
import org.octopusden.octopus.provisioning.service.client.dto.ComponentOriginType
import org.octopusden.octopus.provisioning.service.configuration.ComponentsRegistryProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpStatus
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.net.InetSocketAddress

class ComponentsRegistryClientTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private var requestPath: String? = null
    private var authorization: String? = null

    @AfterEach
    fun stopServer() = server.stop(0)

    private fun client(
        status: Int,
        body: String = "{}",
    ): ComponentsRegistryClient {
        server.createContext("/") { exchange ->
            requestPath = exchange.requestURI.rawPath
            authorization = exchange.requestHeaders.getFirst("Authorization")
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        return ComponentsRegistryClient(
            RestClient.builder(),
            ComponentsRegistryProperties("http://127.0.0.1:${server.address.port}"),
        )
    }

    private fun detail(origin: ComponentOrigin?) = ComponentDetail(id = "c1", name = "comp", origin = origin)

    @Test
    fun `parses the component detail and ignores unknown fields`() {
        val json =
            """
            {"id": "c1", "name": "comp", "labels": ["a"], "canEdit": true, "extra": {"x": 1},
             "origin": {"type": "COMPONENT_TEMPLATE", "id": "tpl", "version": 3, "other": 1},
             "configurations": [{"vcsEntries": [{"vcsPath": null}]}]}
            """.trimIndent()

        val result = client(200, json).getComponent("comp", "tok")

        val expected =
            ComponentDetail(
                id = "c1",
                name = "comp",
                canEdit = true,
                origin = ComponentOrigin(ComponentOriginType.COMPONENT_TEMPLATE, "tpl", 3),
            )
        assertEquals(expected, result)
    }

    @Test
    fun `sends the caller token and the url-encoded id`() {
        client(200, """{"id": "c1", "name": "my comp"}""").getComponent("my comp", "tok")

        assertEquals("Bearer tok", authorization)
        assertEquals("/rest/api/4/components/my%20comp", requestPath)
    }

    @Test
    fun `canEdit is null when absent`() {
        assertNull(client(200, """{"id": "c1", "name": "comp"}""").getComponent("c1", "tok").canEdit)
    }

    @Test
    fun `404 becomes a component-not-found error`() {
        val e = assertThrows<ProvisioningException> { client(404).getComponent("missing", "tok") }

        assertEquals(HttpStatus.NOT_FOUND, e.status)
        assertEquals(ErrorCode.COMPONENT_NOT_FOUND, e.errorCode)
    }

    @Test
    fun `other failures propagate as the rest client exception`() {
        assertThrows<RestClientException> { client(500).getComponent("c1", "tok") }
    }

    @Test
    fun `blank url is rejected`() {
        assertThrows<IllegalArgumentException> { ComponentsRegistryProperties(" ") }
    }

    @Test
    fun `maps a profile origin`() {
        assertEquals(Origin(profile = "p"), detail(ComponentOrigin(ComponentOriginType.PROFILE, "p")).toOrigin())
    }

    @Test
    fun `maps a component template origin with a version`() {
        val origin = detail(ComponentOrigin(ComponentOriginType.COMPONENT_TEMPLATE, "t", 2)).toOrigin()

        assertEquals(Origin(componentTemplate = "t", componentTemplateVersion = "2"), origin)
    }

    @Test
    fun `maps a component template origin without a version`() {
        val origin = detail(ComponentOrigin(ComponentOriginType.COMPONENT_TEMPLATE, "t")).toOrigin()

        assertEquals(Origin(componentTemplate = "t"), origin)
    }

    @Test
    fun `maps no origin to null`() {
        assertNull(detail(null).toOrigin())
    }
}
