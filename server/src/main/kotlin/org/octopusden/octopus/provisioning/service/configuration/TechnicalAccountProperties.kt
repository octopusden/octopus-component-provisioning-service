package org.octopusden.octopus.provisioning.service.configuration

import org.springframework.boot.context.properties.ConfigurationProperties

/** The technical account the service calls vcs-facade with (from Vault); both settings are required. */
@ConfigurationProperties("technical-account")
data class TechnicalAccountProperties(
    val username: String,
    val password: String,
) {
    init {
        require(username.isNotBlank()) { "technical-account.username must not be blank" }
        require(password.isNotBlank()) { "technical-account.password must not be blank" }
    }
}
