package org.octopusden.octopus.provisioning.common.dto.configuration

/**
 * One template: the Maven coordinates of its zip and the placeholders to fill. A plain YAML string binds as the
 * [gav] alone, through [of].
 */
data class TemplateSpec(
    val gav: String,
    val parameters: Map<String, TemplateValue> = emptyMap(),
) {
    companion object {
        @JvmStatic
        fun of(gav: String) = TemplateSpec(gav)
    }
}
