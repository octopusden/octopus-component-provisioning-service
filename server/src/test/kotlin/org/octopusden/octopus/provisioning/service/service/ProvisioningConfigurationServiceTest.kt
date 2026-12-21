package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.configuration.ExtraStage
import org.octopusden.octopus.provisioning.common.dto.configuration.Origin
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.configuration.RepositoryEntry
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateRef
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.resolved.ResolvedBuildChain
import org.octopusden.octopus.provisioning.common.dto.resolved.ResolvedField
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.springframework.http.HttpStatus

class ProvisioningConfigurationServiceTest {
    private val url = "ssh://git@example.com/team/repo.git"
    private val profile = Origin(profile = "p")

    private fun configuration(
        id: String,
        vararg origins: Origin,
        selectable: Boolean = false,
        repositories: List<RepositoryEntry> = emptyList(),
        buildChain: BuildChain = BuildChain(),
    ) = ProvisioningConfiguration(
        id = id,
        version = 1,
        selectable = selectable,
        origins = origins.toList(),
        repositories = repositories,
        buildChain = buildChain,
    )

    private fun resolveRepository(vararg entries: RepositoryEntry) =
        service(configuration("a", profile, repositories = entries.toList())).resolve(profile, listOf(url)).repositories.single()

    private fun resolveBuildChain(buildChain: BuildChain) =
        service(configuration("a", profile, buildChain = buildChain)).resolve(profile, emptyList()).buildChain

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

    @Test
    fun resolveKeepsIdAndVersionAndAnswersOneRepositoryPerUrl() {
        val resolved = service(configuration("a", profile)).resolve(profile, listOf(url, "other"))
        assertEquals("a", resolved.id)
        assertEquals(1, resolved.version)
        assertEquals(listOf(url, "other"), resolved.repositories.map { it.url })
    }

    @Test
    fun resolveOfUnknownOriginIsNotFound() {
        assertNotFound { service(configuration("a", profile)).resolve(Origin(profile = "other"), emptyList()) }
    }

    @Test
    fun regexMatchingTheWholeUrlWinsOverDefault() {
        val matching = RepositoryEntry(urlRegex = "ssh://git@example\\.com/team/.*", useExisting = true)
        val repository = resolveRepository(matching, RepositoryEntry())
        assertEquals(matching, repository.entry)
    }

    @Test
    fun regexMatchingOnlyPartOfTheUrlFallsThroughToDefault() {
        val default = RepositoryEntry()
        val repository = resolveRepository(RepositoryEntry(urlRegex = "team/repo"), default)
        assertEquals(default, repository.entry)
    }

    @Test
    fun noMatchingRegexAndNoDefaultLeavesEntryNull() {
        val repository = resolveRepository(RepositoryEntry(urlRegex = "nothing"))
        assertNull(repository.entry)
        assertEquals(ResolvedField<Boolean>(false), repository.useExisting)
        assertNull(repository.template)
    }

    @Test
    fun fixedUseExistingAndTemplateComeFromTheEntry() {
        val template = TemplateRef(gav = "g:a:1")
        val repository = resolveRepository(RepositoryEntry(useExisting = false, template = template))
        assertEquals(ResolvedField(true, false), repository.useExisting)
        assertEquals(template, repository.template)
    }

    @Test
    fun absentUseExistingIsOpen() {
        assertEquals(ResolvedField<Boolean>(false), resolveRepository(RepositoryEntry()).useExisting)
    }

    @Test
    fun buildChainFieldsSetInTheCatalogueAreFixed() {
        val stages = listOf(ExtraStage(name = "s"))
        val buildChain = resolveBuildChain(BuildChain("Root", "1.2", createRcForce = true, createChecklist = false, extraStages = stages))
        assertEquals(ResolvedField(true, "Root"), buildChain.parentProjectId)
        assertEquals(ResolvedField(true, "1.2"), buildChain.minorVersion)
        assertEquals(ResolvedField(true, true), buildChain.createRcForce)
        assertEquals(ResolvedField(true, false), buildChain.createChecklist)
        assertEquals(stages, buildChain.extraStages)
    }

    @Test
    fun buildChainFieldsNotSetInTheCatalogueAreOpen() = assertAllOpen(resolveBuildChain(BuildChain()))

    @Test
    fun missingBuildChainBlockResolvesAllOpen() {
        val configuration = ProvisioningConfiguration(id = "a", version = 1, origins = listOf(profile))
        assertAllOpen(service(configuration).resolve(profile, emptyList()).buildChain)
    }

    private fun assertAllOpen(buildChain: ResolvedBuildChain) {
        assertEquals(ResolvedField<String>(false), buildChain.parentProjectId)
        assertEquals(ResolvedField<String>(false), buildChain.minorVersion)
        assertEquals(ResolvedField<Boolean>(false), buildChain.createRcForce)
        assertEquals(ResolvedField<Boolean>(false), buildChain.createChecklist)
    }
}
