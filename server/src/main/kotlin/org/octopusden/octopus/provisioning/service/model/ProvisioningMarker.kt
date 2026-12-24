package org.octopusden.octopus.provisioning.service.model

import com.fasterxml.jackson.databind.ObjectMapper
import java.security.MessageDigest
import java.util.TreeMap

/**
 * The marker the service writes as a repository's description: one line of ASCII, at most [MAX_LENGTH] characters.
 * [template] is the template's GAV, or null for a repository created empty.
 */
data class ProvisioningMarker(
    val componentId: String,
    val configurationId: String,
    val configurationVersion: Int,
    val template: String?,
    val hash: String,
) {
    /** `octopus-provisioning/1 c=<componentId> p=<configurationId>@<configurationVersion> t=<template, or -> h=<hash>` */
    fun format(): String = "$PREFIX c=$componentId p=$configurationId@$configurationVersion t=${template ?: NO_TEMPLATE} h=$hash"

    companion object {
        /** vcs-facade's limit for the marker. */
        const val MAX_LENGTH = 255
        const val HASH_LENGTH = 16

        private const val PREFIX = "octopus-provisioning/1"
        private const val NO_TEMPLATE = "-"
        private val FORMAT = Regex("$PREFIX c=(\\S+) p=(\\S+)@(\\d+) t=(\\S+) h=([0-9a-f]{$HASH_LENGTH})")
        private val mapper = ObjectMapper()

        /** The marker expected now for a repository on [branch] filled from [selection], or created empty without one. */
        fun of(
            componentId: String,
            configurationId: String,
            configurationVersion: Int,
            branch: String,
            selection: TemplateSelection?,
        ) = ProvisioningMarker(
            componentId = componentId,
            configurationId = configurationId,
            configurationVersion = configurationVersion,
            template = selection?.gav,
            hash = hash(branch, selection?.gav, selection?.values.orEmpty()),
        )

        /** The marker in [text], or null when [text] is not in the form [format] writes. */
        fun parse(text: String): ProvisioningMarker? {
            val groups = FORMAT.matchEntire(text)?.groupValues ?: return null
            return ProvisioningMarker(
                componentId = groups[1],
                configurationId = groups[2],
                configurationVersion = groups[3].toIntOrNull() ?: return null,
                template = groups[4].takeIf { it != NO_TEMPLATE },
                hash = groups[5],
            )
        }

        /**
         * The first [HASH_LENGTH] lowercase hex characters of the SHA-256 of the UTF-8 bytes of this canonical JSON,
         * on one line without spaces: `{"branch":<branch>,"template":<template or null>,"params":{<params sorted by key>}}`.
         * Changing the canonical form makes every existing marker look changed.
         */
        fun hash(
            branch: String,
            template: String?,
            params: Map<String, String>,
        ): String {
            val canonical = mapOf("branch" to branch, "template" to template, "params" to TreeMap(params))
            val digest = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsString(canonical).toByteArray())
            return digest.joinToString("") { "%02x".format(it) }.take(HASH_LENGTH)
        }
    }
}
