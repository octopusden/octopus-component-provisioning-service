package org.octopusden.octopus.provisioning.service.client

import feign.Request
import feign.Response
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.octopusden.octopus.infrastructure.artifactory.client.ArtifactoryClient
import org.octopusden.octopus.infrastructure.artifactory.client.exception.NotFoundException
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.configuration.ArtifactoryProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpStatus
import java.nio.charset.StandardCharsets

class ArtifactoryTemplateClientTest {
    private val artifactory = mock(ArtifactoryClient::class.java)
    private val client =
        ArtifactoryTemplateClient(artifactory, ArtifactoryProperties("https://artifactory.example.com", "templates", "token"))
    private val path = "templates/com/example/helm-template/1.0/helm-template-1.0.zip"

    @Test
    fun downloadsTheZipAtThePathOfTheGav() {
        val zip = byteArrayOf(1, 2, 3)
        val url = "https://artifactory.example.com/artifactory/$path"
        val request = Request.create(Request.HttpMethod.GET, url, emptyMap(), null, StandardCharsets.UTF_8, null)
        `when`(artifactory.downloadArtifact(path)).thenReturn(
            Response
                .builder()
                .status(200)
                .request(request)
                .headers(emptyMap())
                .body(zip)
                .build(),
        )

        assertArrayEquals(zip, client.download("com.example:helm-template:1.0"))
    }

    @Test
    fun missingZipAnswersBadGatewayWithTheGav() {
        `when`(artifactory.downloadArtifact(path)).thenThrow(NotFoundException("not found"))

        val e = assertThrows<ProvisioningException> { client.download("com.example:helm-template:1.0") }

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        assertEquals(ErrorCode.TEMPLATE_NOT_FOUND, e.errorCode)
        assertEquals("Template 'com.example:helm-template:1.0' was not found in Artifactory", e.message)
    }
}
