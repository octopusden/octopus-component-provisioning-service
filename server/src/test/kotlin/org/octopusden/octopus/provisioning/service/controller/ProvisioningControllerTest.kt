package org.octopusden.octopus.provisioning.service.controller

import org.junit.jupiter.api.Test
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.octopusden.cloud.commons.security.client.AuthServerClient
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainStatus
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningStatus
import org.octopusden.octopus.provisioning.common.dto.provisioning.RepositoryRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.RepositoryStatus
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.configuration.WebSecurityConfig
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.service.ProvisioningConfigurationService
import org.octopusden.octopus.provisioning.service.service.ProvisioningService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(ProvisioningController::class, ProvisioningConfigurationController::class)
@Import(WebSecurityConfig::class, ProvisioningConfigurationService::class)
@EnableConfigurationProperties(ComponentProvisioningProperties::class)
@TestPropertySource(
    properties = [
        "auth-server.url=https://auth.example.com",
        "auth-server.realm=example",
        "component-provisioning.configurations[0].id=regular",
        "component-provisioning.configurations[0].version=1",
    ],
)
class ProvisioningControllerTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var authServerClient: AuthServerClient

    @MockitoBean
    private lateinit var jwtDecoder: JwtDecoder

    @MockitoBean
    private lateinit var service: ProvisioningService

    private val provisioningUrl = "/rest/api/1/components/c-1/provisioning"

    private val request =
        ProvisioningRequest(
            configurationId = "solution",
            buildChain = BuildChainRequest("Root_Team", "1.2"),
            repositories = listOf(RepositoryRequest("ssh://git@example.com/team/repo.git", true)),
        )

    private val requestBody =
        """
        {
          "configurationId": "solution",
          "buildChain": {"parentProjectId": "Root_Team", "minorVersion": "1.2"},
          "repositories": [{"url": "ssh://git@example.com/team/repo.git", "useExisting": true}]
        }
        """.trimIndent()

    @Test
    fun catalogueListStillWorks() {
        mockMvc
            .perform(get("/rest/api/1/configurations").with(jwt()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].id").value("regular"))
    }

    @Test
    fun urlWithoutOriginIsBadRequest() = assertConfigurationsBadRequest("url" to "ssh://git@example.com/a.git")

    @Test
    fun componentTemplateVersionWithoutTemplateIsBadRequest() = assertConfigurationsBadRequest("componentTemplateVersion" to "2")

    @Test
    fun profileWithTemplateIsBadRequest() =
        assertConfigurationsBadRequest("profile" to "regular-external", "componentTemplate" to "solution")

    @Test
    fun resolvedConfigurationWithoutTokenIsUnauthorized() {
        mockMvc
            .perform(get("/rest/api/1/configurations").param("profile", "regular-external"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun statusWithoutTokenIsUnauthorized() {
        mockMvc.perform(get("/rest/api/1/components/c-1/provisioning")).andExpect(status().isUnauthorized)
    }

    @Test
    fun statusAnswersWithTheStatus() {
        val status =
            ProvisioningStatus(
                componentId = "c-1",
                configurationId = "solution",
                configurationVersion = 3,
                repositories = listOf(RepositoryStatus("ssh://git@example.com/team/repo.git", ProvisioningState.CONFLICT, "foreign")),
                buildChain = BuildChainStatus(ProvisioningState.NOT_STARTED),
            )
        `when`(service.getStatus("c-1", "abc")).thenReturn(status)
        mockMvc
            .perform(get(provisioningUrl).with(tokenJwt("abc")))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.componentId").value("c-1"))
            .andExpect(jsonPath("$.repositories[0].state").value("conflict"))
            .andExpect(jsonPath("$.repositories[0].detail").value("foreign"))
            .andExpect(jsonPath("$.buildChain.state").value("not-started"))
        verify(service).getStatus("c-1", "abc", BuildChainRequest())
    }

    @Test
    fun statusPassesTheBuildChainQueryParametersToTheService() {
        `when`(service.getStatus("c-1", "abc", BuildChainRequest("Root_Team", "1.2"))).thenReturn(ProvisioningStatus("c-1"))
        mockMvc
            .perform(get(provisioningUrl).param("parentProjectId", "Root_Team").param("minorVersion", "1.2").with(tokenJwt("abc")))
            .andExpect(status().isOk)
        verify(service).getStatus("c-1", "abc", BuildChainRequest("Root_Team", "1.2"))
    }

    @Test
    fun statusWithoutTheQueryParametersPassesNoBuildChainValues() {
        `when`(service.getStatus("c-1", "abc", BuildChainRequest())).thenReturn(ProvisioningStatus("c-1"))
        mockMvc.perform(get(provisioningUrl).with(tokenJwt("abc"))).andExpect(status().isOk)
        verify(service).getStatus("c-1", "abc", BuildChainRequest())
    }

    @Test
    fun statusOfAnUnknownComponentIsNotFound() {
        `when`(service.getStatus("c-1", "abc"))
            .thenThrow(ProvisioningException(HttpStatus.NOT_FOUND, ErrorCode.COMPONENT_NOT_FOUND, "Component 'c-1' was not found"))
        mockMvc
            .perform(get(provisioningUrl).with(tokenJwt("abc")))
            .andExpect(status().isNotFound)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.errorCode").value("COMPONENT_NOT_FOUND"))
    }

    @Test
    fun provisionWithoutTokenIsUnauthorized() {
        mockMvc
            .perform(
                post("/rest/api/1/components/c-1/provisioning")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(requestBody),
            ).andExpect(status().isUnauthorized)
    }

    @Test
    fun provisionAnswersWithTheStatus() {
        val status =
            ProvisioningStatus(
                componentId = "c-1",
                configurationId = "solution",
                configurationVersion = 3,
                repositories = listOf(RepositoryStatus("ssh://git@example.com/team/repo.git", ProvisioningState.DONE)),
                buildChain = BuildChainStatus(ProvisioningState.NOT_STARTED),
            )
        `when`(service.provision("c-1", "abc", request)).thenReturn(status)
        mockMvc
            .perform(post(provisioningUrl).with(tokenJwt("abc")).contentType(MediaType.APPLICATION_JSON).content(requestBody))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.componentId").value("c-1"))
            .andExpect(jsonPath("$.configurationVersion").value(3))
            .andExpect(jsonPath("$.repositories[0].state").value("done"))
            .andExpect(jsonPath("$.buildChain.state").value("not-started"))
    }

    @Test
    fun provisionPassesTheBearerTokenValueAndTheBodyToTheService() {
        `when`(service.provision("c-1", "abc", request)).thenReturn(ProvisioningStatus("c-1"))
        mockMvc
            .perform(post(provisioningUrl).with(tokenJwt("abc")).contentType(MediaType.APPLICATION_JSON).content(requestBody))
            .andExpect(status().isOk)
        verify(service).provision("c-1", "abc", request)
    }

    @Test
    fun provisionConflictIsAProblemWithTheErrorCode() {
        `when`(service.provision("c-1", "abc", request))
            .thenThrow(ProvisioningException(HttpStatus.CONFLICT, ErrorCode.REPOSITORY_EXISTS, "Repository x: foreign"))
        mockMvc
            .perform(post(provisioningUrl).with(tokenJwt("abc")).contentType(MediaType.APPLICATION_JSON).content(requestBody))
            .andExpect(status().isConflict)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.errorCode").value("REPOSITORY_EXISTS"))
            .andExpect(jsonPath("$.detail").value("Repository x: foreign"))
    }

    @Test
    fun provisionBuildChainConflictIsAProblemWithTheErrorCode() {
        `when`(service.provision("c-1", "abc", request))
            .thenThrow(ProvisioningException(HttpStatus.CONFLICT, ErrorCode.BUILD_CHAIN_CONFLICT, "Project 'P' differs"))
        mockMvc
            .perform(post(provisioningUrl).with(tokenJwt("abc")).contentType(MediaType.APPLICATION_JSON).content(requestBody))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.errorCode").value("BUILD_CHAIN_CONFLICT"))
            .andExpect(jsonPath("$.detail").value("Project 'P' differs"))
    }

    @Test
    fun malformedJsonIsBadRequest() = assertBadRequest("{not json")

    @Test
    fun emptyBodyIsBadRequest() = assertBadRequest("")

    @Test
    fun repositoryWithoutUrlIsBadRequest() = assertBadRequest("""{"repositories": [{"useExisting": true}]}""")

    private fun tokenJwt(value: String) = jwt().jwt { it.tokenValue(value) }

    private fun assertBadRequest(body: String) {
        mockMvc
            .perform(
                post("/rest/api/1/components/c-1/provisioning")
                    .with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body),
            ).andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST"))
    }

    private fun assertConfigurationsBadRequest(vararg params: Pair<String, String>) {
        val request = get("/rest/api/1/configurations").with(jwt())
        params.forEach { (name, value) -> request.param(name, value) }
        mockMvc
            .perform(request)
            .andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST"))
    }
}
