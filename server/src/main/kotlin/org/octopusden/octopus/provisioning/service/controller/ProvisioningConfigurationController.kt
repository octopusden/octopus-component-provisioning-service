package org.octopusden.octopus.provisioning.service.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.resolved.ResolvedConfiguration
import org.octopusden.octopus.provisioning.service.service.ProvisioningConfigurationService
import org.octopusden.octopus.provisioning.service.service.ProvisioningException
import org.octopusden.octopus.provisioning.service.service.ProvisioningService
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("rest/api/1/configurations", produces = [MediaType.APPLICATION_JSON_VALUE])
@Tag(name = "Configurations", description = "The provisioning-configuration catalogue")
@ApiResponse(
    responseCode = "401",
    description = "No valid token",
    content = [Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = Schema(implementation = ProblemDetail::class))],
)
class ProvisioningConfigurationController(
    private val service: ProvisioningConfigurationService,
    private val provisioningService: ProvisioningService,
) {
    @GetMapping
    @Operation(
        summary = "The catalogue, or the configuration that serves an origin",
        description = "Without `profile` and `componentTemplate`, returns the catalogue: a list of provisioning " +
            "configurations. With `profile`, or `componentTemplate` and an optional `componentTemplateVersion`, " +
            "returns the one configuration that serves that origin, each field listed as fixed or open, and each " +
            "`url` with the repository entry that matched it. `profile` and `componentTemplate` cannot be " +
            "combined, `componentTemplateVersion` needs `componentTemplate`, and `url` needs an origin. " +
            "The origin lookup answers 501 until implemented.",
    )
    @ApiResponse(
        responseCode = "200",
        description = "A list of provisioning configurations, or the resolved configuration when an origin is given",
        content = [
            Content(
                schema = Schema(
                    oneOf = [ResolvedConfiguration::class, Array<ProvisioningConfiguration>::class],
                ),
            ),
        ],
    )
    @ApiResponse(
        responseCode = "400",
        description = "A parameter combination that is not allowed",
        content = [Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = Schema(implementation = ProblemDetail::class))],
    )
    @ApiResponse(
        responseCode = "422",
        description = "The origin has no configuration",
        content = [Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = Schema(implementation = ProblemDetail::class))],
    )
    @ApiResponse(
        responseCode = "501",
        description = "Origin lookup is not implemented yet",
        content = [Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = Schema(implementation = ProblemDetail::class))],
    )
    fun getConfigurations(
        @Parameter(description = "A component profile") @RequestParam(required = false) profile: String?,
        @Parameter(description = "A component template") @RequestParam(required = false) componentTemplate: String?,
        @Parameter(description = "The component template's version") @RequestParam(required = false) componentTemplateVersion: String?,
        @Parameter(description = "A repository SSH URL; repeatable") @RequestParam(name = "url", required = false) urls: List<String>?,
    ): Any {
        checkParameters(profile, componentTemplate, componentTemplateVersion, urls)
        return if (profile == null && componentTemplate == null) {
            service.getConfigurations()
        } else {
            provisioningService.resolveConfiguration(profile, componentTemplate, componentTemplateVersion, urls.orEmpty())
        }
    }

    private fun checkParameters(
        profile: String?,
        componentTemplate: String?,
        componentTemplateVersion: String?,
        urls: List<String>?,
    ) {
        val message = when {
            profile != null && componentTemplate != null -> "profile and componentTemplate cannot be combined"
            componentTemplateVersion != null && componentTemplate == null -> "componentTemplateVersion requires componentTemplate"
            !urls.isNullOrEmpty() && profile == null && componentTemplate == null -> "url requires profile or componentTemplate"
            else -> return
        }
        throw ProvisioningException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, message)
    }
}
