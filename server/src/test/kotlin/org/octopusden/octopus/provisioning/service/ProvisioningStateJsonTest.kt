package org.octopusden.octopus.provisioning.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.common.dto.resolved.ResolvedField
import org.octopusden.octopus.provisioning.common.dto.resolved.ResolvedRepository

class ProvisioningStateJsonTest {
    private val mapper: ObjectMapper = jacksonObjectMapper()

    @Test
    fun stateSerialisesAsItsKebabCaseName() {
        val names =
            mapOf(
                ProvisioningState.NOT_STARTED to "not-started",
                ProvisioningState.IN_PROGRESS to "in-progress",
                ProvisioningState.DONE to "done",
                ProvisioningState.EXISTING to "existing",
                ProvisioningState.CONFLICT to "conflict",
                ProvisioningState.UNKNOWN to "unknown",
            )
        assertEquals(ProvisioningState.entries.toSet(), names.keys)
        names.forEach { (state, name) -> assertEquals("\"$name\"", mapper.writeValueAsString(state)) }
    }

    @Test
    fun stateDeserialisesFromItsKebabCaseName() {
        assertEquals(ProvisioningState.IN_PROGRESS, mapper.readValue("\"in-progress\"", ProvisioningState::class.java))
    }

    @Test
    fun useExistingSerialisesWithABooleanValue() {
        val json = mapper.writeValueAsString(ResolvedRepository(url = "u", useExisting = ResolvedField(true, false)))
        assertEquals("""{"fixed":true,"value":false}""", mapper.readTree(json).get("useExisting").toString())
    }
}
