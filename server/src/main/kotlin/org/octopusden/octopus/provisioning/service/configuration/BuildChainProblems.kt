package org.octopusden.octopus.provisioning.service.configuration

import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain

private const val COMPILE = "COMPILE"
private const val RC = "RC"
private const val RELEASE = "RELEASE"

/**
 * The problems of a build chain's stageOrder, each starting with [where]. Nothing is checked without a stageOrder.
 *
 * The order must hold COMPILE, RC, RELEASE and every extra stage, each once and nothing else, with COMPILE before RC,
 * RC before RELEASE and RELEASE last. RC is required in the order, not in the chain: teamcity-automation creates the
 * RC stage only for an explicit, external distribution or with createRcForce, and the checklist only together with
 * the RC. When no RC is created, its position in the order is skipped. COMPILE and RELEASE are always created.
 */
internal fun BuildChain.problems(where: String): List<String> {
    val order = stageOrder ?: return emptyList()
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
