package org.octopusden.octopus.provisioning.service.configuration

import org.octopusden.octopus.provisioning.common.dto.configuration.Origin
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateRef
import org.octopusden.octopus.provisioning.service.model.ProvisioningMarker
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * The service's settings. The catalogue is per-environment configuration. It is validated when it is loaded:
 * a catalogue with any problem stops the application from starting, with one message listing all of them.
 *
 * ```yaml
 * component-provisioning:
 *   configurations:
 *     - id: regular
 *       version: 1
 *       origins: [ { profile: regular-external }, { profile: regular-internal } ]
 * ```
 *
 * The calls to vcs-facade and teamcity-automation-service go through the gateway with a technical
 * account (`technical-account.username` and `password`, from Vault), sent as HTTP Basic auth.
 * The gateway turns it into a Bearer token. The components registry is called with the caller's token.
 */
@ConfigurationProperties("component-provisioning")
data class ComponentProvisioningProperties(
    val configurations: List<ProvisioningConfiguration> = emptyList(),
    val allowedTargets: AllowedTargets = AllowedTargets(),
    val buildChain: BuildChainSettings = BuildChainSettings(),
) {
    init {
        val problems = originProblems() + configurations.flatMap { it.problems() }
        require(problems.isEmpty()) { "Invalid provisioning catalogue:\n" + problems.joinToString("\n") }
    }

    private fun ProvisioningConfiguration.problems(): List<String> =
        identityProblems() + repositoryProblems() + markerProblems() + buildChain.problems("Configuration '$id'")

    /** Each origin may be served by one configuration only; a template without a version counts as its own origin. */
    private fun originProblems(): List<String> {
        val servedBy = mutableMapOf<Origin, String>()
        return configurations.flatMap { configuration ->
            configuration.origins.mapNotNull { origin ->
                val shape = origin.shapeProblem()
                val first = servedBy.putIfAbsent(origin, configuration.id)
                when {
                    shape != null -> "Configuration '${configuration.id}': $shape"
                    first != null -> "Configuration '${configuration.id}': origin $origin is already served by '$first'"
                    else -> null
                }
            }
        }
    }

    private fun Origin.shapeProblem(): String? =
        when {
            (profile == null) == (componentTemplate == null) -> "origin $this must set exactly one of profile and componentTemplate"
            profile != null && componentTemplateVersion != null -> "origin $this has a componentTemplateVersion without a componentTemplate"
            else -> null
        }

    /** The id and version end up in the marker, which must be readable back. */
    private fun ProvisioningConfiguration.identityProblems(): List<String> =
        listOfNotNull(
            "Configuration '$id': id must not be blank or contain whitespace".takeIf { id.isBlank() || id.any(Char::isWhitespace) },
            "Configuration '$id': version must be 0 or more".takeIf { version < 0 },
        )

    private fun ProvisioningConfiguration.repositoryProblems(): List<String> {
        val problems = mutableListOf<String>()
        val seen = mutableSetOf<String?>()
        repositories.forEach { entry ->
            if (null in seen) {
                val name = entry.urlRegex ?: "(default)"
                problems += "Configuration '$id': repository entry $name comes after the default entry, never matches"
            } else if (!seen.add(entry.urlRegex)) {
                problems += "Configuration '$id': repository entry ${entry.urlRegex} repeats an earlier urlRegex and never matches"
            }
            entry.template?.let { problems += it.problems("Configuration '$id': repository entry ${entry.urlRegex ?: "(default)"}") }
            entry.urlRegex?.let { regex ->
                runCatching { Regex(regex) }.onFailure { problems += "Configuration '$id': urlRegex '$regex' is not a valid regex" }
            }
        }
        return problems
    }

    /** The longest marker the configuration can produce, with or without a template, must fit the marker limit. */
    private fun ProvisioningConfiguration.markerProblems(): List<String> {
        val templates = listOf<String?>(null) + repositories.flatMap { it.template?.gavs().orEmpty() }
        val longest =
            templates.maxOf { template ->
                ProvisioningMarker(
                    COMPONENT_ID_PLACEHOLDER,
                    id,
                    version,
                    template,
                    "0".repeat(ProvisioningMarker.HASH_LENGTH),
                ).format().length
            }
        if (longest <= ProvisioningMarker.MAX_LENGTH) return emptyList()
        return listOf("Configuration '$id': the longest marker is $longest characters, the limit is ${ProvisioningMarker.MAX_LENGTH}")
    }

    private fun TemplateRef.gavs(): List<String> = listOfNotNull(gav) + byLabel.orEmpty().values.map { it.gav }

    private companion object {
        /** As long as a UUID, the longest component id. */
        const val COMPONENT_ID_PLACEHOLDER = "00000000-0000-0000-0000-000000000000"
    }
}
