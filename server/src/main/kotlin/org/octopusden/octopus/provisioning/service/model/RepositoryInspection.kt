package org.octopusden.octopus.provisioning.service.model

import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState

/**
 * What was found for one repository. [detail] explains a `CONFLICT` or `UNKNOWN`. [marker] (the exact description to
 * send on a create) and [selection] are set only for `NOT_STARTED` and `IN_PROGRESS`.
 */
data class RepositoryInspection(
    val state: ProvisioningState,
    val detail: String? = null,
    val marker: String? = null,
    val selection: TemplateSelection? = null,
)
