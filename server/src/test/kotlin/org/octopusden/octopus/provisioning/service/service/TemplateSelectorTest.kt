package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateRef
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateSpec
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateValue
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.TemplateSelection
import org.springframework.http.HttpStatus

class TemplateSelectorTest {
    private val selector = TemplateSelector()
    private val component = ComponentDetail("id-1", "comp", displayName = "Comp Title", labels = setOf("helm"))

    private fun byLabel(vararg specs: Pair<String, TemplateSpec>) = TemplateRef(byLabel = specs.toMap())

    private fun assertRefused(
        template: TemplateRef,
        component: ComponentDetail = this.component,
    ): ProvisioningException {
        val e = assertThrows(ProvisioningException::class.java) { selector.select(template, component) }
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
        assertEquals(ErrorCode.INVALID_REQUEST, e.errorCode)
        return e
    }

    @Test
    fun noTemplateSelectsNothing() = assertNull(selector.select(null, component))

    @Test
    fun fixedGavWithoutParameters() =
        assertEquals(TemplateSelection("g:a:1", emptyMap()), selector.select(TemplateRef.of("g:a:1"), component))

    @Test
    fun fixedTemplateFillsAllThreeSources() {
        val parameters =
            mapOf(
                "N" to TemplateValue.COMPONENT_NAME,
                "T" to TemplateValue.COMPONENT_DISPLAY_NAME,
                "I" to TemplateValue.COMPONENT_ID,
            )
        val selection = selector.select(TemplateRef(gav = "g:a:1", parameters = parameters), component)
        assertEquals(TemplateSelection("g:a:1", mapOf("N" to "comp", "T" to "Comp Title", "I" to "id-1")), selection)
    }

    @Test
    fun byLabelPicksTheSingleMatchingEntryWithItsOwnParameters() {
        val template =
            byLabel(
                "helm" to TemplateSpec("g:helm:1", mapOf("N" to TemplateValue.COMPONENT_NAME)),
                "ansible" to TemplateSpec("g:ansible:1", mapOf("I" to TemplateValue.COMPONENT_ID)),
            )
        assertEquals(TemplateSelection("g:helm:1", mapOf("N" to "comp")), selector.select(template, component))
    }

    @Test
    fun byLabelWithNoMatchingLabelIsRefused() {
        val e = assertRefused(byLabel("ansible" to TemplateSpec("g:ansible:1")))
        assertTrue(e.message!!.contains("ansible"))
        assertTrue(e.message!!.contains("helm"))
    }

    @Test
    fun byLabelWithTwoMatchingLabelsIsRefused() {
        assertRefused(
            byLabel("helm" to TemplateSpec("g:helm:1"), "ansible" to TemplateSpec("g:ansible:1")),
            component.copy(labels = setOf("helm", "ansible")),
        )
    }

    @Test
    fun nullDisplayNameIsRefusedNamingThePlaceholder() {
        val e =
            assertRefused(
                TemplateRef(gav = "g:a:1", parameters = mapOf("TITLE" to TemplateValue.COMPONENT_DISPLAY_NAME)),
                component.copy(displayName = null),
            )
        assertTrue(e.message!!.contains("TITLE"))
        assertTrue(e.message!!.contains("comp"))
    }

    @Test
    fun blankNameIsRefused() {
        assertRefused(TemplateRef(gav = "g:a:1", parameters = mapOf("N" to TemplateValue.COMPONENT_NAME)), component.copy(name = " "))
    }
}
