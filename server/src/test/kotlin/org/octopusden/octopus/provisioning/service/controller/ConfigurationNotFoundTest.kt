package org.octopusden.octopus.provisioning.service.controller

import org.junit.jupiter.api.Test
import org.octopusden.cloud.commons.security.client.AuthServerClient
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.configuration.WebSecurityConfig
import org.octopusden.octopus.provisioning.service.service.ProvisioningConfigurationService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(ProvisioningConfigurationController::class)
@Import(WebSecurityConfig::class, ProvisioningConfigurationService::class)
@EnableConfigurationProperties(ComponentProvisioningProperties::class)
@TestPropertySource(
    properties = [
        "auth-server.url=https://auth.example.com",
        "auth-server.realm=example",
    ],
)
class ConfigurationNotFoundTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var authServerClient: AuthServerClient

    @MockitoBean
    private lateinit var jwtDecoder: JwtDecoder

    @Test
    fun originWithoutConfigurationIsUnprocessable() {
        mockMvc
            .perform(get("/rest/api/1/configurations").param("profile", "regular-external").with(jwt()))
            .andExpect(status().isUnprocessableEntity)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(422))
            .andExpect(jsonPath("$.errorCode").value("CONFIGURATION_NOT_FOUND"))
    }
}
