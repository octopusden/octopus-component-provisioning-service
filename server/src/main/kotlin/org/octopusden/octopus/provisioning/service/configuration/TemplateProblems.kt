package org.octopusden.octopus.provisioning.service.configuration

import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateRef

private val GAV = Regex("[^:\\s]+:[^:\\s]+:[^:\\s]+")
private val PLACEHOLDER = Regex("[A-Za-z_][A-Za-z0-9_]*")

/** The problems of a repository entry's template, each starting with [where]. */
internal fun TemplateRef.problems(where: String): List<String> {
    val problems = mutableListOf<String>()

    fun check(
        gav: String,
        names: Set<String>,
        label: String,
    ) {
        val at = if (label.isEmpty()) where else "$where, label '$label'"
        if (!GAV.matches(gav)) problems += "$at: gav '$gav' is not <groupId>:<artifactId>:<version>"
        names.filterNot { PLACEHOLDER.matches(it) }.forEach { problems += "$at: placeholder name '$it' is not a valid name" }
    }
    when {
        (gav == null) == (byLabel == null) -> problems += "$where: template must set exactly one of gav and byLabel"
        gav != null -> check(gav!!, parameters.keys, "")
        byLabel!!.isEmpty() -> problems += "$where: template byLabel is empty"
        else -> byLabel!!.forEach { (label, spec) -> check(spec.gav, spec.parameters.keys, label) }
    }
    if (byLabel != null && parameters.isNotEmpty()) {
        problems += "$where: template parameters belong to each byLabel entry, not next to byLabel"
    }
    return problems
}
