package org.octopusden.octopus.provisioning.service.model

/** The template picked for a component and the filled placeholder values (placeholder name to value). */
data class TemplateSelection(
    val gav: String,
    val values: Map<String, String>,
)
