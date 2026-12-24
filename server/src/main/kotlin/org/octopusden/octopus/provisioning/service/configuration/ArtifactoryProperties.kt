package org.octopusden.octopus.provisioning.service.configuration

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Where the template zips are downloaded from; all three are required.
 * [url] is the host URL without the `/artifactory` path, which the client adds. [token] is a bearer token.
 */
@ConfigurationProperties("artifactory")
data class ArtifactoryProperties(
    val url: String,
    val repository: String,
    val token: String,
) {
    init {
        require(url.isNotBlank()) { "artifactory.url must not be blank" }
        require(repository.isNotBlank()) { "artifactory.repository must not be blank" }
        require(token.isNotBlank()) { "artifactory.token must not be blank" }
    }
}
