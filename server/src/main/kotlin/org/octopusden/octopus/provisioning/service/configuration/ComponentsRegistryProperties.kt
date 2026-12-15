package org.octopusden.octopus.provisioning.service.configuration

import org.springframework.boot.context.properties.ConfigurationProperties

/** Base URL of the components registry, used by the component detail client; required. */
@ConfigurationProperties("components-registry")
data class ComponentsRegistryProperties(
    val url: String,
) {
    init {
        require(url.isNotBlank()) { "components-registry.url must not be blank" }
    }
}
