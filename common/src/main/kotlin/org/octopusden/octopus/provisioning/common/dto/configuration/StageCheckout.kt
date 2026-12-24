package org.octopusden.octopus.provisioning.common.dto.configuration

import com.fasterxml.jackson.annotation.JsonProperty

/** What an extra stage checks out. On the wire each constant is its lower-case name: `compile` and `none`. */
enum class StageCheckout {
    /** The sources of the compile stage. */
    @JsonProperty("compile")
    COMPILE,

    /** Nothing. */
    @JsonProperty("none")
    NONE,
}
