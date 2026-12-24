package org.octopusden.octopus.provisioning.service.configuration

import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.configuration.ExtraStage

private const val COMPILE = "COMPILE"
private const val RC = "RC"
private const val RELEASE = "RELEASE"
private val RESERVED_NAMES = setOf(COMPILE, RC, RELEASE)
private val SOURCES = setOf(COMPILE, RC)
private val PARAMETER_NAME = Regex("[A-Za-z0-9._-]+")

/**
 * The problems of a build chain's extra stages and stageOrder, each starting with [where]. They follow the rules
 * teamcity-automation applies to a build chain request, so a catalogue breaking them does not load.
 *
 * - An extra stage name is not blank, has no leading or trailing whitespace, is unique and is not COMPILE, RC or
 *   RELEASE.
 * - Each `parametersFrom` source is COMPILE or RC, and each parameter name fully matches `[A-Za-z0-9._-]+`.
 * - A stageOrder, when given, holds COMPILE, RC, RELEASE and every extra stage, each once and nothing else, with
 *   COMPILE before RC, RC before RELEASE and RELEASE last. RC is required in the order, not in the chain:
 *   teamcity-automation creates the RC stage only for an explicit, external distribution or with createRcForce, and
 *   the checklist only together with the RC. When no RC is created, its position in the order is skipped. COMPILE and
 *   RELEASE are always created.
 * - A `parametersFrom` source comes before the stage in the stage order: the stageOrder when given, else COMPILE, the
 *   extra stages in list order, RC, RELEASE.
 *
 * The stageOrder is checked only when the stage names are valid, and the position of the sources only when the names
 * and the stageOrder are. A mistake is then reported once. Whether an RC is created and whether a template exists are
 * not checked here.
 */
internal fun BuildChain.problems(where: String): List<String> {
    val nameProblems = extraStages.nameProblems(where)
    val orderProblems = if (nameProblems.isEmpty()) stageOrder?.let { orderProblems(where, it) }.orEmpty() else emptyList()
    val positionProblems =
        if (nameProblems.isEmpty() && orderProblems.isEmpty()) {
            extraStages.positionProblems(where, stageOrder ?: defaultOrder())
        } else {
            emptyList()
        }
    return nameProblems + extraStages.sourceProblems(where) + orderProblems + positionProblems
}

private fun BuildChain.defaultOrder() = listOf(COMPILE) + extraStages.map { it.name } + listOf(RC, RELEASE)

private fun List<ExtraStage>.nameProblems(where: String): List<String> {
    val problems = mutableListOf<String>()
    forEachIndexed { index, stage ->
        when {
            stage.name.isBlank() -> problems += "$where: extra stage ${index + 1} has a blank name"
            stage.name != stage.name.trim() -> problems += "$where: extra stage '${stage.name}' has leading or trailing whitespace"
            stage.name in RESERVED_NAMES -> problems += "$where: extra stage name '${stage.name}' is reserved"
        }
    }
    map { it.name }
        .filter { it.isNotBlank() }
        .groupingBy { it }
        .eachCount()
        .filterValues { it > 1 }
        .keys
        .forEach { problems += "$where: extra stage name '$it' is used more than once" }
    return problems
}

private fun List<ExtraStage>.sourceProblems(where: String): List<String> =
    flatMap { stage ->
        val at = "$where: extra stage '${stage.name}'"
        stage.parametersFrom.flatMap { (source, parameters) ->
            listOfNotNull("$at takes parameters from '$source', which is not $COMPILE or $RC".takeIf { source !in SOURCES }) +
                parameters
                    .filterNot { PARAMETER_NAME.matches(it) }
                    .map { "$at has the parameter name '$it' from '$source', which must match $PARAMETER_NAME" }
        }
    }

private fun BuildChain.orderProblems(
    where: String,
    order: List<String>,
): List<String> {
    val expected = listOf(COMPILE, RC, RELEASE) + extraStages.map { it.name }
    val problems = mutableListOf<String>()
    expected.filter { it !in order }.forEach { problems += "$where: stageOrder is missing '$it'" }
    order.filter { it !in expected }.distinct().forEach { problems += "$where: stageOrder has an unknown entry '$it'" }
    order.filter { order.count { other -> other == it } > 1 }.distinct().forEach { problems += "$where: stageOrder repeats '$it'" }
    if (problems.isEmpty() && !order.isSorted()) {
        problems += "$where: stageOrder must have $COMPILE before $RC, $RC before $RELEASE, and $RELEASE last"
    }
    return problems
}

private fun List<String>.isSorted() = indexOf(COMPILE) < indexOf(RC) && indexOf(RC) < indexOf(RELEASE) && last() == RELEASE

private fun List<ExtraStage>.positionProblems(
    where: String,
    order: List<String>,
): List<String> =
    flatMap { stage ->
        stage.parametersFrom.keys
            .filter { it in SOURCES && order.indexOf(it) > order.indexOf(stage.name) }
            .map { "$where: extra stage '${stage.name}' takes parameters from '$it', which does not come before it in the stage order" }
    }
