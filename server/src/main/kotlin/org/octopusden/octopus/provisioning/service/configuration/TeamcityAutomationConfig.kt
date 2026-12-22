package org.octopusden.octopus.provisioning.service.configuration

import org.octopusden.octopus.teamcityautomationservice.client.TeamcityAutomationServiceClient
import org.octopusden.octopus.teamcityautomationservice.client.impl.ClassicTeamcityAutomationServiceClient
import org.octopusden.octopus.teamcityautomationservice.client.impl.TeamcityAutomationServiceClientParametersProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class TeamcityAutomationConfig {
    @Bean
    fun teamcityAutomationServiceClient(
        properties: TeamcityAutomationServiceProperties,
        technicalAccount: TechnicalAccountProperties,
    ): TeamcityAutomationServiceClient = ClassicTeamcityAutomationServiceClient(teamcityAutomationParameters(properties, technicalAccount))

    /** Calls teamcity-automation-service as the technical account; the read timeout leaves room for creating a chain. */
    internal fun teamcityAutomationParameters(
        properties: TeamcityAutomationServiceProperties,
        technicalAccount: TechnicalAccountProperties,
    ): TeamcityAutomationServiceClientParametersProvider =
        object : TeamcityAutomationServiceClientParametersProvider {
            override fun getApiUrl(): String = properties.url

            override fun getConnectTimeoutInMillis(): Int = CONNECT_TIMEOUT_MILLIS

            override fun getReadTimeoutInMillis(): Int = READ_TIMEOUT_MILLIS

            override fun getBasicCredentials(): String = "${technicalAccount.username}:${technicalAccount.password}"
        }

    private companion object {
        const val CONNECT_TIMEOUT_MILLIS = 10_000
        const val READ_TIMEOUT_MILLIS = 300_000
    }
}
