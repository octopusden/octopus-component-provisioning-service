package org.octopusden.octopus.provisioning.common.dto.provisioning

/**
 * Values for the build chain fields. A field the configuration fixes may be omitted; a different value is a 422.
 * A field it leaves open must be given while the build chain step is enabled.
 */
data class BuildChainRequest(
    val parentProjectId: String? = null,
    val minorVersion: String? = null,
    val createRcForce: Boolean? = null,
    val createChecklist: Boolean? = null,
)
