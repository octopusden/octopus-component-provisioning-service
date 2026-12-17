package org.octopusden.octopus.provisioning.service.model

import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateRef

/**
 * One distinct repository URL of a component: its [branch] from the components registry, whether it is to be used as
 * is, and the catalogue entry's [template] (null: created empty).
 */
data class RepositoryTarget(
    val url: String,
    val branch: String,
    val useExisting: Boolean,
    val template: TemplateRef?,
)
