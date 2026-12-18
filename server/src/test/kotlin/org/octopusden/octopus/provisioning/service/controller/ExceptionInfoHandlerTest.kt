package org.octopusden.octopus.provisioning.service.controller

import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when`
import org.octopusden.cloud.commons.security.client.AuthServerClient
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.configuration.WebSecurityConfig
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.service.ProvisioningService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(ProvisioningController::class)
@Import(WebSecurityConfig::class)
@TestPropertySource(
    properties = [
        "auth-server.url=https://auth.example.com",
        "auth-server.realm=example",
    ],
)
class ExceptionInfoHandlerTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var authServerClient: AuthServerClient

    @MockitoBean
    private lateinit var jwtDecoder: JwtDecoder

    @MockitoBean
    private lateinit var service: ProvisioningService

    @Test
    fun unexpectedExceptionIsAGenericProblem() {
        `when`(service.getStatus("c-1", "token")).thenThrow(IllegalStateException("secret upstream detail"))

        mockMvc
            .perform(get("/rest/api/1/components/c-1/provisioning").with(jwt()))
            .andExpect(status().isInternalServerError)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(500))
            .andExpect(jsonPath("$.title").value("Internal Server Error"))
            .andExpect(jsonPath("$.type").value("about:blank"))
            .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"))
            .andExpect(content().string(not(containsString("secret upstream detail"))))
    }

    @Test
    fun provisioningExceptionKeepsItsStatusAndCode() {
        `when`(service.getStatus("c-1", "token"))
            .thenThrow(ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.CONFIGURATION_NOT_FOUND, "no configuration"))

        mockMvc
            .perform(get("/rest/api/1/components/c-1/provisioning").with(jwt()))
            .andExpect(status().isUnprocessableEntity)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(422))
            .andExpect(jsonPath("$.detail").value("no configuration"))
            .andExpect(jsonPath("$.errorCode").value("CONFIGURATION_NOT_FOUND"))
    }

    @Test
    fun springErrorResponseKeepsItsStatusAndHeaders() {
        mockMvc
            .perform(delete("/rest/api/1/components/c-1/provisioning").with(jwt()))
            .andExpect(status().isMethodNotAllowed)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().exists("Allow"))
            .andExpect(jsonPath("$.status").value(405))
    }

    @Test
    fun accessDeniedIsLeftToSpringSecurity() {
        `when`(service.getStatus("c-1", "token")).thenThrow(AccessDeniedException("no"))

        mockMvc
            .perform(get("/rest/api/1/components/c-1/provisioning").with(jwt()))
            .andExpect(status().isForbidden)
    }

    @Test
    fun authenticationExceptionIsLeftToSpringSecurity() {
        `when`(service.getStatus("c-1", "token")).thenThrow(BadCredentialsException("no"))

        mockMvc
            .perform(get("/rest/api/1/components/c-1/provisioning").with(jwt()))
            .andExpect(status().isUnauthorized)
    }
}
