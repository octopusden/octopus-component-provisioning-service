package org.octopusden.octopus.provisioning.service.model

import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState

/** What was found for the build chain. [detail] explains every state but `NOT_STARTED` and `DONE`. */
data class BuildChainInspection(
    val state: ProvisioningState,
    val detail: String? = null,
)
