package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.configuration.Origin
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.configuration.RepositoryEntry
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.resolved.ResolvedBuildChain
import org.octopusden.octopus.provisioning.common.dto.resolved.ResolvedConfiguration
import org.octopusden.octopus.provisioning.common.dto.resolved.ResolvedField
import org.octopusden.octopus.provisioning.common.dto.resolved.ResolvedRepository
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class ProvisioningConfigurationService(
    private val properties: ComponentProvisioningProperties,
) {
    /** The catalogue as configured. */
    fun getConfigurations(): List<ProvisioningConfiguration> = properties.configurations

    /**
     * Selects the configuration for [origin]: by profile, or by component template, where an entry with the same
     * version wins over an entry without a version. Without an [origin], [configurationId] must name a selectable
     * configuration; with one, [configurationId] is ignored.
     *
     * @throws ProvisioningException with [ErrorCode.CONFIGURATION_NOT_FOUND] when nothing matches
     */
    fun select(
        origin: Origin?,
        configurationId: String? = null,
    ): ProvisioningConfiguration =
        if (origin == null) {
            properties.configurations.find { it.id == configurationId && it.selectable }
                ?: notFound("No selectable configuration with id '$configurationId'")
        } else {
            selectByOrigin(origin) ?: notFound("No configuration for origin $origin")
        }

    /**
     * The configuration selected as by [select], with each field fixed or open, and for each of [urls] the first
     * repository entry whose regex matches the whole URL, or else the default entry.
     */
    fun resolve(
        origin: Origin?,
        urls: List<String>,
        configurationId: String? = null,
    ): ResolvedConfiguration {
        val configuration = select(origin, configurationId)
        return ResolvedConfiguration(
            id = configuration.id,
            version = configuration.version,
            buildChain = resolveBuildChain(configuration.buildChain),
            repositories = urls.map { resolveRepository(it, configuration.repositories) },
        )
    }

    private fun resolveBuildChain(buildChain: BuildChain) =
        ResolvedBuildChain(
            parentProjectId = resolveField(buildChain.parentProjectId),
            minorVersion = resolveField(buildChain.minorVersion),
            createRcForce = resolveField(buildChain.createRcForce),
            createChecklist = resolveField(buildChain.createChecklist),
            extraStages = buildChain.extraStages,
        )

    /** The first of [entries] whose regex matches the whole [url], or else the default entry, or null. */
    fun findEntry(
        url: String,
        entries: List<RepositoryEntry>,
    ): RepositoryEntry? = entries.find { it.urlRegex?.toRegex()?.matches(url) == true } ?: entries.find { it.urlRegex == null }

    private fun resolveRepository(
        url: String,
        entries: List<RepositoryEntry>,
    ): ResolvedRepository {
        val entry = findEntry(url, entries)
        return ResolvedRepository(url, entry, resolveField(entry?.useExisting), entry?.template)
    }

    private fun <T : Any> resolveField(value: T?) = if (value != null) ResolvedField(true, value) else ResolvedField<T>(false)

    private fun selectByOrigin(origin: Origin): ProvisioningConfiguration? =
        if (origin.profile != null) {
            properties.configurations.find { c -> c.origins.any { it.profile == origin.profile } }
        } else {
            origin.componentTemplateVersion?.let { findByTemplate(origin.componentTemplate, it) }
                ?: findByTemplate(origin.componentTemplate, null)
        }

    private fun findByTemplate(
        template: String?,
        version: String?,
    ): ProvisioningConfiguration? =
        properties.configurations.find { c ->
            c.origins.any { it.componentTemplate == template && it.componentTemplateVersion == version }
        }

    private fun notFound(message: String): Nothing =
        throw ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.CONFIGURATION_NOT_FOUND, message)
}
