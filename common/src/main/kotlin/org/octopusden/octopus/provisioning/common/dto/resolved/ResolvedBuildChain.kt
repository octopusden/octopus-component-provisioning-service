package org.octopusden.octopus.provisioning.common.dto.resolved

import org.octopusden.octopus.provisioning.common.dto.configuration.ExtraStage

/** The build chain options of a resolved configuration. Extra stages are never open. */
data class ResolvedBuildChain(
    val parentProjectId: ResolvedField<String>,
    val minorVersion: ResolvedField<String>,
    val extraStages: List<ExtraStage> = emptyList(),
)
