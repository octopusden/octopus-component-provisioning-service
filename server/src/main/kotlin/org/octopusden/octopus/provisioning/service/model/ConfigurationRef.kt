package org.octopusden.octopus.provisioning.service.model

/**
 * The provisioning configuration as recorded on a build chain: `<configuration id>@<version>`, for example
 * `solution@3`. A configuration id has no whitespace but may contain `@`, so the version is what follows the last `@`.
 */
data class ConfigurationRef(
    val id: String,
    val version: Int,
) {
    fun format(): String = "$id@$version"

    companion object {
        /** The reference in [text], or null when [text] is not in the form [format] writes. */
        fun parse(text: String): ConfigurationRef? {
            val id = text.substringBeforeLast('@', "")
            val version = text.substringAfterLast('@').toIntOrNull()
            return if (id.isEmpty() || id.any { it.isWhitespace() } || version == null) null else ConfigurationRef(id, version)
        }
    }
}
