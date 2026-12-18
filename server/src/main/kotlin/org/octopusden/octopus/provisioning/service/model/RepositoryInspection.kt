package org.octopusden.octopus.provisioning.service.model

import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState

/**
 * What was found for one repository. [detail] explains a `CONFLICT` or `UNKNOWN`. [errorCode] is set only for a
 * `CONFLICT`: `REPOSITORY_EXISTS` when the repository was not created for this component, `REPOSITORY_CONFLICT` when
 * it is ours but the recorded inputs differ. [marker] (the exact description to send on a create) and [selection]
 * are set only for `NOT_STARTED` and `IN_PROGRESS`.
 */
data class RepositoryInspection(
    val state: ProvisioningState,
    val detail: String? = null,
    val marker: String? = null,
    val selection: TemplateSelection? = null,
    val errorCode: ErrorCode? = null,
)
