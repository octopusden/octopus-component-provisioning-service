package org.octopusden.octopus.provisioning.common.dto.configuration

import com.fasterxml.jackson.annotation.JsonProperty

/** Where a template placeholder's value comes from. All values are read from the components registry. */
enum class TemplateValue {
    @JsonProperty("componentName")
    COMPONENT_NAME,

    @JsonProperty("componentDisplayName")
    COMPONENT_DISPLAY_NAME,

    @JsonProperty("componentId")
    COMPONENT_ID,
}
