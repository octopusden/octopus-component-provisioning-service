package org.octopusden.octopus.provisioning.service.configuration

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import org.springframework.boot.info.BuildProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Sets the title and version shown in the OpenAPI document and the Swagger UI. */
@Configuration
class OpenApiConfig {
    @Bean
    fun openApi(buildProperties: BuildProperties): OpenAPI =
        OpenAPI().info(Info().title("Component Provisioning Service").version(buildProperties.version))
}
