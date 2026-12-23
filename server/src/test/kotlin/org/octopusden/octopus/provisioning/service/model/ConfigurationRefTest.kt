package org.octopusden.octopus.provisioning.service.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ConfigurationRefTest {
    @Test
    fun formatsAndParsesBack() {
        assertEquals("solution@3", ConfigurationRef("solution", 3).format())
        assertEquals(ConfigurationRef("solution", 3), ConfigurationRef.parse("solution@3"))
    }

    @Test
    fun splitsAtTheLastAt() {
        assertEquals(ConfigurationRef("a@b", 2), ConfigurationRef.parse("a@b@2"))
    }

    @Test
    fun rejectsWhatIsNotInTheForm() {
        listOf("solution", "@3", "solution@", "solution@x", "so lution@3", "").forEach { assertNull(ConfigurationRef.parse(it), it) }
    }
}
