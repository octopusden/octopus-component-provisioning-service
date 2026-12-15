package org.octopusden.octopus.provisioning.service.client

import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.configuration.ComponentsRegistryProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException

/** Reads component details from the components registry v4 API. */
@Component
class ComponentsRegistryClient(
    builder: RestClient.Builder,
    properties: ComponentsRegistryProperties,
) {
    private val restClient = builder.baseUrl(properties.url).build()

    /**
     * Fetches the component with the given id (a UUID or a name) using the caller's own token, since the
     * registry evaluates `canEdit` for whoever calls. A 404 becomes [ProvisioningException]; any other
     * failure propagates as the RestClient exception.
     */
    fun getComponent(
        id: String,
        bearerToken: String,
    ): ComponentDetail =
        try {
            restClient
                .get()
                .uri("/rest/api/4/components/{id}", id)
                .header(HttpHeaders.AUTHORIZATION, "Bearer $bearerToken")
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(ComponentDetail::class.java)
                ?: error("Components registry returned an empty body for component '$id'")
        } catch (e: RestClientResponseException) {
            if (e.statusCode != HttpStatus.NOT_FOUND) throw e
            throw ProvisioningException(HttpStatus.NOT_FOUND, ErrorCode.COMPONENT_NOT_FOUND, "Component '$id' was not found")
        }
}
