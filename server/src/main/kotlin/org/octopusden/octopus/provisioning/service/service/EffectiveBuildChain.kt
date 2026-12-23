package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainRequest

/**
 * This build chain with each of its open fields (`parentProjectId`, `minorVersion`, `createRcForce`,
 * `createChecklist`) taken from [requested]: a fixed value wins over a different requested one. A field open in both
 * stays null.
 */
fun BuildChain.filledFrom(requested: BuildChainRequest?): BuildChain =
    copy(
        parentProjectId = parentProjectId ?: requested?.parentProjectId,
        minorVersion = minorVersion ?: requested?.minorVersion,
        createRcForce = createRcForce ?: requested?.createRcForce,
        createChecklist = createChecklist ?: requested?.createChecklist,
    )
