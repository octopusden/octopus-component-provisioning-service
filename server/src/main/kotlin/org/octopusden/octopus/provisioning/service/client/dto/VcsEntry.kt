package org.octopusden.octopus.provisioning.service.client.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/** The fields this service reads from the components registry `VcsEntryResponse`; the rest is ignored. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class VcsEntry(
    val vcsPath: String,
    val branch: String? = null,
)
