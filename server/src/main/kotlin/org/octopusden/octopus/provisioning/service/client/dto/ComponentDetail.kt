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
    val displayName: String? = null,
    val labels: Set<String> = emptySet(),
    val configurations: List<ComponentConfiguration> = emptyList(),
) {
    /**
     * The VCS entries of all configuration rows, each (path, branch) pair once, in registry order.
     *
     * The row type is not modelled: only base rows and the `vcs.settings` marker row carry entries, and the other
     * rows have none, so taking every row is enough and an unexpected row cannot fail the decode.
     */
    fun vcsEntries(): List<VcsEntry> = configurations.flatMap { it.vcsEntries }.distinct()

    /** The profile or component template the component was created from, or null if it has none. */
    fun toOrigin(): Origin? =
        when (origin?.type) {
            null -> null
            ComponentOriginType.PROFILE -> Origin(profile = origin.id)
            ComponentOriginType.COMPONENT_TEMPLATE ->
                Origin(componentTemplate = origin.id, componentTemplateVersion = origin.version?.toString())
        }
}
