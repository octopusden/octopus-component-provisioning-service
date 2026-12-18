package org.octopusden.octopus.provisioning.service.client.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/** The fields this service reads from a components registry `ComponentConfigurationResponse` row; the rest is ignored. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ComponentConfiguration(
    val vcsEntries: List<VcsEntry> = emptyList(),
)
