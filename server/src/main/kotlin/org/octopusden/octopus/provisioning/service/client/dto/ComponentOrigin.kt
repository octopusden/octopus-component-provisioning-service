package org.octopusden.octopus.provisioning.service.client.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class ComponentOrigin(
    val type: ComponentOriginType,
    val id: String,
    val version: Int? = null,
)
