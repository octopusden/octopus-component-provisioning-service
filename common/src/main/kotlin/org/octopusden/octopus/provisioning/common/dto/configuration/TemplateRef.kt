package org.octopusden.octopus.provisioning.common.dto.configuration

/**
 * The repository template: either one fixed template, or one per component label. Exactly one of [gav] and
 * [byLabel] is set. [parameters] go with [gav]; with [byLabel] each entry carries its own.
 *
 * A fixed template is a plain string or a block:
 *
 * ```yaml
 * template: "<groupId>:ww-template:<version>"
 * ```
 *
 * ```yaml
 * template:
 *   gav: "<groupId>:ww-template:<version>"
 *   parameters:
 *     APP_NAME: componentName
 * ```
 *
 * A template by label maps each label to a plain string or a block:
 *
 * ```yaml
 * template:
 *   byLabel:
 *     helm:
 *       gav: "<groupId>:helm-template:<version>"
 *       parameters:
 *         APP_NAME: componentName
 *     ansible: "<groupId>:ansible-template:<version>"
 * ```
 *
 * Spring Boot's binder turns a plain string into [gav] through [of].
 */
data class TemplateRef(
    val gav: String? = null,
    val parameters: Map<String, TemplateValue> = emptyMap(),
    val byLabel: Map<String, TemplateSpec>? = null,
) {
    companion object {
        @JvmStatic
        fun of(gav: String) = TemplateRef(gav = gav)
    }
}
