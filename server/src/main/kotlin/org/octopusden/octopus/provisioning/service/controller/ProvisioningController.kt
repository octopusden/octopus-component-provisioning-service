package org.octopusden.octopus.provisioning.service.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningStatus
import org.octopusden.octopus.provisioning.service.service.ProvisioningService
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("rest/api/1/components/{id}/provisioning", produces = [MediaType.APPLICATION_JSON_VALUE])
@Tag(name = "Provisioning", description = "Provision a component and read the state of what was provisioned")
@ApiResponse(responseCode = "401", description = "No valid token; the `WWW-Authenticate` header says why, and there is no body")
class ProvisioningController(
    private val service: ProvisioningService,
) {
    @GetMapping
    @Operation(summary = "The state of each repository and of the build chain of the component")
    @ApiResponse(responseCode = "200", description = "The provisioning status")
    @ApiResponse(responseCode = "404", description = "Unknown component")
    @ApiResponse(responseCode = "422", description = "No configuration for the origin of the component, or the component has no origin")
    fun getStatus(
        @Parameter(description = "The component's id in the components registry")
        @PathVariable id: String,
        @Parameter(
            description = "The build chain parent project. Only needed when the configuration leaves it open; " +
                "without it the build chain is `unknown`. A value the configuration fixes wins over this one.",
        )
        @RequestParam(required = false) parentProjectId: String?,
        @Parameter(
            description = "The minor version of the build chain. Only needed when the configuration leaves it open; " +
                "without it the build chain is `unknown`. A value the configuration fixes wins over this one.",
        )
        @RequestParam(required = false) minorVersion: String?,
        @AuthenticationPrincipal jwt: Jwt,
    ): ProvisioningStatus = service.getStatus(id, jwt.tokenValue, BuildChainRequest(parentProjectId, minorVersion))

    @PostMapping
    @Operation(
        summary = "Provision the component, or continue after a failure",
        description = "Safe to repeat: each step does only what its state says is missing. The build chain fields " +
            "`parentProjectId`, `minorVersion`, `createRcForce` and `createChecklist` are open unless the catalogue fixes them.",
    )
    @ApiResponse(responseCode = "200", description = "The provisioning status after the request")
    @ApiResponse(responseCode = "403", description = "A failed authorization check")
    @ApiResponse(responseCode = "404", description = "Unknown component")
    @ApiResponse(responseCode = "409", description = "A repository exists but was not created for this component, or conflicts with it")
    @ApiResponse(
        responseCode = "422",
        description = "No configuration for the origin, a label that does not pick exactly one template entry, an empty " +
            "template value, a repository without a branch or with several branches, a fixed field given a different value, " +
            "or an open build chain field without a value while the build chain step is enabled",
    )
    @ApiResponse(responseCode = "502", description = "A template zip is missing or unreadable, or vcs-facade failed")
    fun provision(
        @Parameter(description = "The component's id in the components registry")
        @PathVariable id: String,
        @RequestBody request: ProvisioningRequest,
        @AuthenticationPrincipal jwt: Jwt,
    ): ProvisioningStatus = service.provision(id, jwt.tokenValue, request)
}
