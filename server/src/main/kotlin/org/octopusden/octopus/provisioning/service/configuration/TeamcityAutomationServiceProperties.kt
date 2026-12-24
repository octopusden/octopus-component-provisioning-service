package org.octopusden.octopus.provisioning.service.configuration

import org.springframework.boot.context.properties.ConfigurationProperties

/** Base URL of teamcity-automation-service, used to read and create build chains; required. */
@ConfigurationProperties("teamcity-automation-service")
data class TeamcityAutomationServiceProperties(
    val url: String,
) {
    init {
        require(url.isNotBlank()) { "teamcity-automation-service.url must not be blank" }
    }
}
