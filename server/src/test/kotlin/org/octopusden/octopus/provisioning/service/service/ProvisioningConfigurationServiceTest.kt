package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.octopusden.octopus.provisioning.common.dto.configuration.Origin
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.springframework.http.HttpStatus

class ProvisioningConfigurationServiceTest {
    private fun configuration(
        id: String,
        vararg origins: Origin,
        selectable: Boolean = false,
    ) = ProvisioningConfiguration(id = id, version = 1, selectable = selectable, origins = origins.toList())

    private fun template(version: String? = null) = Origin(componentTemplate = "t", componentTemplateVersion = version)

    private fun service(vararg configurations: ProvisioningConfiguration) =
        ProvisioningConfigurationService(ComponentProvisioningProperties(configurations.toList()))

    private fun assertSelects(
        expectedId: String,
        service: ProvisioningConfigurationService,
        origin: Origin,
    ) = assertEquals(expectedId, service.select(origin).id)

    private fun assertNotFound(block: () -> Unit) {
        val exception = assertThrows(ProvisioningException::class.java, block)
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, exception.status)
        assertEquals(ErrorCode.CONFIGURATION_NOT_FOUND, exception.errorCode)
    }

    @Test
    fun selectsByProfile() {
        val service = service(configuration("a", Origin(profile = "p1")), configuration("b", Origin(profile = "p2")))
        assertSelects("b", service, Origin(profile = "p2"))
    }

    @Test
    fun unversionedTemplateEntryMatchesAnyVersionAndNone() {
        val service = service(configuration("a", template()))
        assertSelects("a", service, template("1"))
        assertSelects("a", service, template())
    }

    @Test
    fun versionedTemplateEntryMatchesOnlyItsVersion() {
        val service = service(configuration("a", template("1")))
        assertSelects("a", service, template("1"))
        assertNotFound { service.select(template("2")) }
        assertNotFound { service.select(template()) }
    }

    @Test
    fun versionedTemplateEntryWinsOverUnversioned() {
        val service = service(configuration("any", template()), configuration("v1", template("1")))
        assertSelects("v1", service, template("1"))
        assertSelects("any", service, template("2"))
        assertSelects("any", service, template())
    }

    @Test
    fun noMatchingOriginIsNotFound() {
        val service = service(configuration("a", Origin(profile = "p"), template()))
        assertNotFound { service.select(Origin(profile = "other")) }
        assertNotFound { service.select(Origin(componentTemplate = "other")) }
    }

    @Test
    fun withoutOriginSelectsSelectableConfigurationById() {
        val service = service(configuration("a", selectable = true))
        assertEquals("a", service.select(null, "a").id)
    }

    @Test
    fun withoutOriginRefusesNonSelectableUnknownOrMissingId() {
        val service = service(configuration("a"))
        assertNotFound { service.select(null, "a") }
        assertNotFound { service.select(null, "unknown") }
        assertNotFound { service.select(null) }
    }

    @Test
    fun configurationIdIsIgnoredWithOrigin() {
        val service = service(configuration("a", Origin(profile = "p")), configuration("b", selectable = true))
        assertEquals("a", service.select(Origin(profile = "p"), "b").id)
    }
}
