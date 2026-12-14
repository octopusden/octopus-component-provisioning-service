package org.octopusden.octopus.provisioning.common.dto.resolved

/** A field that is fixed with its [value], or open for the caller to supply. */
data class ResolvedField<T>(
    val fixed: Boolean,
    val value: T? = null,
)
