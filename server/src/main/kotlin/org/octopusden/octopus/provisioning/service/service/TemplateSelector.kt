package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateRef
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateValue
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.TemplateSelection
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class TemplateSelector {
    /**
     * The template for [component] with its placeholder values filled from the component, or null without a [template].
     * A template by label needs exactly one of its labels on the component.
     *
     * @throws ProvisioningException with [ErrorCode.INVALID_REQUEST] when the labels do not pick one entry, or a value
     * is empty for the component
     */
    fun select(
        template: TemplateRef?,
        component: ComponentDetail,
    ): TemplateSelection? {
        if (template == null) return null
        val (gav, parameters) =
            if (template.byLabel == null) {
                template.gav!! to template.parameters
            } else {
                val matching = template.byLabel!!.filterKeys { it in component.labels }
                if (matching.size != 1) {
                    invalid(
                        "Component ${component.name} must have exactly one of the labels ${template.byLabel!!.keys}, " +
                            "it has ${component.labels}",
                    )
                }
                matching.values.single().let { it.gav to it.parameters }
            }
        return TemplateSelection(gav, parameters.mapValues { (name, source) -> valueOf(name, source, component) })
    }

    private fun valueOf(
        name: String,
        source: TemplateValue,
        component: ComponentDetail,
    ): String {
        val value =
            when (source) {
                TemplateValue.COMPONENT_NAME -> component.name
                TemplateValue.COMPONENT_DISPLAY_NAME -> component.displayName
                TemplateValue.COMPONENT_ID -> component.id
            }
        if (value.isNullOrBlank()) invalid("Placeholder $name takes its value from $source, which is empty for component ${component.name}")
        return value
    }

    private fun invalid(message: String): Nothing =
        throw ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, message)
}
