package org.octopusden.octopus.provisioning.service.configuration

import org.octopusden.octopus.infrastructure.artifactory.client.ArtifactoryClassicClient
import org.octopusden.octopus.infrastructure.artifactory.client.ArtifactoryClient
import org.octopusden.octopus.infrastructure.client.commons.ClientParametersProvider
import org.octopusden.octopus.infrastructure.client.commons.CredentialProvider
import org.octopusden.octopus.infrastructure.client.commons.StandardBearerTokenCredentialProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class ArtifactoryConfig {
    @Bean
    fun artifactoryClient(properties: ArtifactoryProperties): ArtifactoryClient =
        ArtifactoryClassicClient(
            object : ClientParametersProvider {
                override fun getApiUrl(): String = properties.url

                override fun getAuth(): CredentialProvider = StandardBearerTokenCredentialProvider(properties.token)
            },
        )
}
