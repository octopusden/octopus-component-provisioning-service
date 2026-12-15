package org.octopusden.octopus.provisioning.service.configuration

import io.swagger.v3.core.converter.ModelConverters
import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.media.Content
import io.swagger.v3.oas.models.media.MediaType
import io.swagger.v3.oas.models.media.Schema
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.boot.info.BuildProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.ProblemDetail

/** Sets the title and version shown in the OpenAPI document and the Swagger UI. */
@Configuration
class OpenApiConfig {
    @Bean
    fun openApi(buildProperties: BuildProperties): OpenAPI =
        OpenAPI().info(Info().title("Component Provisioning Service").version(buildProperties.version))

    /**
     * Gives every 4xx and 5xx response an `application/problem+json` [ProblemDetail] body, replacing the
     * return-type content springdoc adds by default.
     */
    @Bean
    fun problemDetailCustomizer(): OpenApiCustomizer =
        OpenApiCustomizer { openApi ->
            val components = openApi.components ?: Components().also { openApi.components = it }
            val resolved = ModelConverters.getInstance().readAllAsResolvedSchema(ProblemDetail::class.java)
            resolved.referencedSchemas.forEach { (name, schema) -> components.addSchemas(name, schema) }
            val problem =
                MediaType().schema(Schema<Any>().`$ref`("#/components/schemas/ProblemDetail"))
            for (path in openApi.paths.orEmpty().values) {
                for (operation in path.readOperations()) {
                    for ((code, response) in operation.responses.orEmpty()) {
                        if (isError(code)) {
                            response.content = Content().addMediaType("application/problem+json", problem)
                        }
                    }
                }
            }
        }

    private fun isError(code: String) = code.startsWith("4") || code.startsWith("5")
}
