package org.octopusden.octopus.provisioning.service.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.MessageDigest

class ProvisioningMarkerTest {
    private val params = mapOf("B" to "2", "A" to "1")
    private val hash = ProvisioningMarker.hash("main", "g:a:1", params)
    private val marker = ProvisioningMarker("c-1", "regular", 3, "g:a:1", hash)

    @Test
    fun hashIsPinnedToTheCanonicalForm() {
        val canonical = """{"branch":"main","template":"g:a:1","params":{"A":"1","B":"2"}}"""
        val sha256 = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(sha256.take(16), hash)
        assertEquals("a23857393df7cdb3", hash)
    }

    @Test
    fun hashIgnoresTheOrderOfParams() = assertEquals(hash, ProvisioningMarker.hash("main", "g:a:1", mapOf("A" to "1", "B" to "2")))

    @Test
    fun hashChangesWithBranchTemplateAndParamValue() {
        assertNotEquals(hash, ProvisioningMarker.hash("dev", "g:a:1", params))
        assertNotEquals(hash, ProvisioningMarker.hash("main", "g:a:2", params))
        assertNotEquals(hash, ProvisioningMarker.hash("main", "g:a:1", mapOf("A" to "1", "B" to "3")))
    }

    @Test
    fun nullTemplateHashesDifferentlyFromASetOne() =
        assertNotEquals(ProvisioningMarker.hash("main", null, params), ProvisioningMarker.hash("main", "g:a:1", params))

    @Test
    fun formatWritesTheDocumentedLine() = assertEquals("octopus-provisioning/1 c=c-1 p=regular@3 t=g:a:1 h=$hash", marker.format())

    @Test
    fun formatAndParseRoundTripWithTemplate() = assertEquals(marker, ProvisioningMarker.parse(marker.format()))

    @Test
    fun formatAndParseRoundTripWithoutTemplate() {
        val empty = marker.copy(template = null)
        assertTrue(empty.format().contains(" t=- "))
        assertEquals(empty, ProvisioningMarker.parse(empty.format()))
    }

    @Test
    fun parseRefusesWhatIsNotAMarker() {
        assertNull(ProvisioningMarker.parse("garbage"))
        assertNull(ProvisioningMarker.parse(""))
        assertNull(ProvisioningMarker.parse("octopus-provisioning/1 c=c-1 p=regular@3 t=g:a:1"))
    }

    @Test
    fun ofWithSelectionRecordsTheGavAndHashesBranchGavAndValues() {
        val selection = TemplateSelection("g:a:1", params)
        val expected = ProvisioningMarker.of("c-1", "regular", 3, "main", selection)
        assertEquals(marker, expected)
        assertEquals("g:a:1", expected.template)
    }

    @Test
    fun ofWithoutSelectionIsCreatedEmpty() {
        val empty = ProvisioningMarker.of("c-1", "regular", 3, "main", null)
        assertNull(empty.template)
        assertTrue(empty.format().contains(" t=- "))
        assertEquals(ProvisioningMarker.hash("main", null, emptyMap()), empty.hash)
    }

    @Test
    fun ofIsStableAndChangesWithBranchAndValue() {
        val selection = TemplateSelection("g:a:1", params)
        val first = ProvisioningMarker.of("c-1", "regular", 3, "main", selection)
        assertEquals(first, ProvisioningMarker.of("c-1", "regular", 3, "main", selection))
        assertNotEquals(first.hash, ProvisioningMarker.of("c-1", "regular", 3, "dev", selection).hash)
        assertNotEquals(
            first.hash,
            ProvisioningMarker
                .of(
                    "c-1",
                    "regular",
                    3,
                    "main",
                    TemplateSelection(
                        "g:a:1",
                        mapOf(
                            "A" to "1",
                            "B" to "3",
                        ),
                    ),
                ).hash,
        )
    }
}
