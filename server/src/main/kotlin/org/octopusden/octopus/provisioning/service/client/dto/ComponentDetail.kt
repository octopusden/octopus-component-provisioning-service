package org.octopusden.octopus.provisioning.service.client.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.octopusden.octopus.provisioning.common.dto.configuration.Origin

/** The fields this service reads from the components registry v4 `ComponentDetailResponse`; the rest is ignored. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ComponentDetail(
    val id: String,
    val name: String,
    val canEdit: Boolean? = null,
    val origin: ComponentOrigin? = null,
) {
    /** The profile or component template the component was created from, or null if it has none. */
    fun toOrigin(): Origin? =
        when (origin?.type) {
            null -> null
            ComponentOriginType.PROFILE -> Origin(profile = origin.id)
            ComponentOriginType.COMPONENT_TEMPLATE ->
                Origin(componentTemplate = origin.id, componentTemplateVersion = origin.version?.toString())
        }
}
