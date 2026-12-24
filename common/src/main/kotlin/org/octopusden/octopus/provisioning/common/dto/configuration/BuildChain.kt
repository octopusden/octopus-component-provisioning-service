package org.octopusden.octopus.provisioning.common.dto.configuration

/**
 * The build chain options passed to the automation service. An absent parentProjectId, minorVersion, createRcForce
 * or createChecklist is open for the caller. branchSpec, stageOrder and extraStages are set only here.
 */
data class BuildChain(
    val parentProjectId: String? = null,
    val minorVersion: String? = null,
    val createRcForce: Boolean? = null,
    val createChecklist: Boolean? = null,
    val branchSpec: String? = null,
    val stageOrder: List<String>? = null,
    val extraStages: List<ExtraStage> = emptyList(),
)
