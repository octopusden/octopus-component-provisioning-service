package org.octopusden.octopus.provisioning.service.configuration

/** Settings of the build chain step; [enabled] turns the step on (off: provisioning creates repositories only). */
data class BuildChainSettings(
    val enabled: Boolean = false,
)
