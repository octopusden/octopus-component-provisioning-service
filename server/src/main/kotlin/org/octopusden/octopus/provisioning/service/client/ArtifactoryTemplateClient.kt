package org.octopusden.octopus.provisioning.service.client

import org.octopusden.octopus.infrastructure.artifactory.client.ArtifactoryClient
import org.octopusden.octopus.infrastructure.artifactory.client.downloadArtifactTo
import org.octopusden.octopus.infrastructure.artifactory.client.exception.NotFoundException
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.configuration.ArtifactoryProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.io.ByteArrayOutputStream

/** Downloads template zips from Artifactory. */
@Component
class ArtifactoryTemplateClient(
    private val artifactoryClient: ArtifactoryClient,
    private val properties: ArtifactoryProperties,
) {
    /**
     * Downloads `<artifactId>-<version>.zip` (no classifier) of the `groupId:artifactId:version` coordinates.
     * A missing zip becomes [ProvisioningException]; any other failure propagates unchanged.
     */
    @Suppress("SwallowedException") // the answer names the GAV; the upstream message adds nothing
    fun download(gav: String): ByteArray {
        val (groupId, artifactId, version) = gav.split(":")
        val path = "${properties.repository}/${groupId.replace('.', '/')}/$artifactId/$version/$artifactId-$version.zip"
        return try {
            ByteArrayOutputStream().also { artifactoryClient.downloadArtifactTo(path, it) }.toByteArray()
        } catch (e: NotFoundException) {
            throw ProvisioningException(
                HttpStatus.BAD_GATEWAY,
                ErrorCode.TEMPLATE_NOT_FOUND,
                "Template '$gav' was not found in Artifactory",
            )
        }
    }
}
