package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.Origin
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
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
