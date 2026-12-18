package org.octopusden.octopus.provisioning.service.configuration

import org.springframework.boot.context.properties.ConfigurationProperties

/** Base URL of vcs-facade, used to create and read repositories; required. */
@ConfigurationProperties("vcs-facade")
data class VcsFacadeProperties(
    val url: String,
) {
    init {
        require(url.isNotBlank()) { "vcs-facade.url must not be blank" }
    }
}
