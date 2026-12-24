package org.octopusden.octopus.provisioning.service.configuration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.configuration.ExtraStage
import org.octopusden.octopus.provisioning.common.dto.configuration.Origin
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.configuration.RepositoryEntry
import org.octopusden.octopus.provisioning.common.dto.configuration.StageCheckout
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateRef
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateSpec
import org.octopusden.octopus.provisioning.common.dto.configuration.TemplateValue
import org.octopusden.octopus.provisioning.service.model.ProvisioningMarker
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration

class ComponentProvisioningPropertiesTest {
    @Configuration
    @EnableConfigurationProperties(ComponentProvisioningProperties::class)
    class TestConfig

    private val runner =
        ApplicationContextRunner()
            .withInitializer(ConfigDataApplicationContextInitializer())
            .withUserConfiguration(TestConfig::class.java)

    private val profile = Origin(profile = "p")
    private val template = Origin(componentTemplate = "t")
    private val spec = TemplateSpec("g:a:1")
    private val extraStages = listOf(ExtraStage(name = "UAT"))

    @Test
    fun emptyCatalogueByDefault() {
        runner.run { context ->
            val properties = context.getBean(ComponentProvisioningProperties::class.java)
            assertTrue(properties.configurations.isEmpty())
        }
    }

    @Test
    fun buildChainIsDisabledByDefault() {
        runner.run { context ->
            assertFalse(context.getBean(ComponentProvisioningProperties::class.java).buildChain.enabled)
        }
    }

    @Test
    fun aLeftoverAllowedTargetsPropertyDoesNotStopStartup() {
        runner.withPropertyValues("component-provisioning.allowed-targets.build-chain-parent-projects[0]=Root").run { context ->
            assertNull(context.startupFailure)
        }
    }

    @Test
    fun buildChainEnabledBinds() {
        runner.withPropertyValues("component-provisioning.build-chain.enabled=true").run { context ->
            assertTrue(context.getBean(ComponentProvisioningProperties::class.java).buildChain.enabled)
        }
    }

    @Test
    fun sampleCatalogueBinds() {
        runner.withPropertyValues("spring.config.location=classpath:/sample-catalogue.yaml").run { context ->
            val properties = context.getBean(ComponentProvisioningProperties::class.java)
            val (solution, regular, ww) = properties.configurations
            assertEquals(3, properties.configurations.size)

            assertEquals("solution", solution.id)
            assertEquals(3, solution.version)
            assertFalse(solution.selectable)
            assertEquals(listOf(Origin(componentTemplate = "solution")), solution.origins)
            assertEquals(
                TemplateRef(
                    byLabel =
                        mapOf(
                            "helm" to
                                TemplateSpec(
                                    "com.example:helm-template:1.0",
                                    mapOf("APP_NAME" to TemplateValue.COMPONENT_NAME, "APP_TITLE" to TemplateValue.COMPONENT_DISPLAY_NAME),
                                ),
                            "ansible" to TemplateSpec("com.example:ansible-template:1.0"),
                        ),
                ),
                solution.repositories.single().template,
            )
            assertNull(solution.repositories.single().urlRegex)
            assertNull(solution.repositories.single().useExisting)
            val chain = solution.buildChain
            assertEquals("example-project", chain.parentProjectId)
            assertNull(chain.minorVersion)
            assertEquals(
                listOf(
                    ExtraStage(
                        name = "Deploy to QA [Manual]",
                        template = "CDComponentDeploy",
                        checkout = StageCheckout.COMPILE,
                        parametersFrom = mapOf("COMPILE" to listOf("DISTRIBUTION_ARTIFACTS_COORDINATES", "BUILD_VERSION")),
                    ),
                    ExtraStage(name = "UAT"),
                ),
                chain.extraStages,
            )

            assertEquals("regular", regular.id)
            assertEquals(listOf(Origin(profile = "regular-external"), Origin(profile = "regular-internal")), regular.origins)
            assertTrue(regular.repositories.isEmpty())
            assertEquals(BuildChain(), regular.buildChain)

            assertTrue(ww.selectable)
            assertEquals(Origin(componentTemplate = "ww", componentTemplateVersion = "2"), ww.origins.single())
            val (shared, default) = ww.repositories
            assertEquals("ssh://git@.*/shared\\.git", shared.urlRegex)
            assertEquals(true, shared.useExisting)
            assertNull(shared.template)
            assertNull(default.urlRegex)
            assertNull(default.useExisting)
            assertEquals(TemplateRef(gav = "com.example:ww-template:1.0"), default.template)
        }
    }

    private fun configuration(
        id: String,
        origins: List<Origin> = emptyList(),
        repositories: List<RepositoryEntry> = emptyList(),
        version: Int = 1,
        buildChain: BuildChain = BuildChain(),
    ) = ProvisioningConfiguration(id = id, version = version, origins = origins, repositories = repositories, buildChain = buildChain)

    private fun problemsOf(vararg configurations: ProvisioningConfiguration): List<String> =
        assertThrows(IllegalArgumentException::class.java) {
            ComponentProvisioningProperties(configurations.toList())
        }.message!!.lines().drop(1)

    private fun assertSingleProblem(
        expectedPart: String,
        vararg configurations: ProvisioningConfiguration,
    ) {
        val problems = problemsOf(*configurations)
        assertEquals(1, problems.size, problems.toString())
        assertTrue(problems.single().contains(expectedPart), problems.single())
    }

    @Test
    fun validCatalogueIsAccepted() {
        val repositories = listOf(RepositoryEntry(urlRegex = "a.*"), RepositoryEntry(urlRegex = "b.*"), RepositoryEntry())
        val properties =
            ComponentProvisioningProperties(
                listOf(
                    configuration("a", listOf(profile, template), repositories),
                    configuration("b", listOf(Origin(componentTemplate = "t", componentTemplateVersion = "1"))),
                ),
            )
        assertEquals(2, properties.configurations.size)
    }

    @Test
    fun sameProfileTwiceIsRefused() = assertSingleProblem("'b'", configuration("a", listOf(profile)), configuration("b", listOf(profile)))

    @Test
    fun sameTemplateWithoutVersionTwiceIsRefused() =
        assertSingleProblem("'b'", configuration("a", listOf(template)), configuration("b", listOf(template)))

    @Test
    fun sameTemplateVersionTwiceIsRefused() {
        val versioned = Origin(componentTemplate = "t", componentTemplateVersion = "1")
        assertSingleProblem("'b'", configuration("a", listOf(versioned)), configuration("b", listOf(versioned)))
    }

    @Test
    fun originWithBothProfileAndTemplateIsRefused() =
        assertSingleProblem("exactly one", configuration("a", listOf(Origin(profile = "p", componentTemplate = "t"))))

    @Test
    fun originWithNeitherProfileNorTemplateIsRefused() = assertSingleProblem("exactly one", configuration("a", listOf(Origin())))

    @Test
    fun templateVersionWithoutTemplateIsRefused() =
        assertSingleProblem("componentTemplateVersion", configuration("a", listOf(Origin(profile = "p", componentTemplateVersion = "1"))))

    @Test
    fun twoDefaultRepositoryEntriesAreRefused() =
        assertSingleProblem("default", configuration("a", repositories = listOf(RepositoryEntry(), RepositoryEntry())))

    @Test
    fun entryAfterDefaultIsRefused() =
        assertSingleProblem("'a'", configuration("a", repositories = listOf(RepositoryEntry(), RepositoryEntry(urlRegex = "x"))))

    @Test
    fun repeatedUrlRegexIsRefused() =
        assertSingleProblem(
            "repeats",
            configuration("a", repositories = listOf(RepositoryEntry(urlRegex = "x"), RepositoryEntry(urlRegex = "x"))),
        )

    @Test
    fun invalidUrlRegexIsRefused() =
        assertSingleProblem("not a valid regex", configuration("a", repositories = listOf(RepositoryEntry(urlRegex = "("))))

    private fun stageOrderProblem(
        expectedPart: String,
        vararg stageOrder: String,
    ) = assertSingleProblem(
        expectedPart,
        configuration("a", buildChain = BuildChain(stageOrder = stageOrder.toList(), extraStages = extraStages)),
    )

    @Test
    fun validStageOrderIsAccepted() {
        val chain = BuildChain(stageOrder = listOf("COMPILE", "UAT", "RC", "RELEASE"), extraStages = extraStages)
        val properties = ComponentProvisioningProperties(listOf(configuration("a", buildChain = chain)))
        assertEquals(chain, properties.configurations.single().buildChain)
    }

    @Test
    fun missingStageOrderIsAccepted() {
        ComponentProvisioningProperties(listOf(configuration("a", buildChain = BuildChain(extraStages = extraStages))))
    }

    @Test
    fun stageOrderWithoutCompileIsRefused() = stageOrderProblem("missing 'COMPILE'", "RC", "UAT", "RELEASE")

    @Test
    fun stageOrderWithoutRcIsRefused() = stageOrderProblem("missing 'RC'", "COMPILE", "UAT", "RELEASE")

    @Test
    fun stageOrderWithoutReleaseIsRefused() = stageOrderProblem("missing 'RELEASE'", "COMPILE", "RC", "UAT")

    @Test
    fun stageOrderWithRepeatedEntryIsRefused() = stageOrderProblem("repeats 'UAT'", "COMPILE", "RC", "UAT", "UAT", "RELEASE")

    @Test
    fun stageOrderWithoutExtraStageIsRefused() = stageOrderProblem("missing 'UAT'", "COMPILE", "RC", "RELEASE")

    @Test
    fun stageOrderWithUnknownEntryIsRefused() = stageOrderProblem("unknown entry 'QA'", "COMPILE", "RC", "UAT", "QA", "RELEASE")

    @Test
    fun stageOrderWithReleaseNotLastIsRefused() = stageOrderProblem("RELEASE last", "COMPILE", "RC", "RELEASE", "UAT")

    @Test
    fun stageOrderWithRcBeforeCompileIsRefused() = stageOrderProblem("COMPILE before RC", "RC", "COMPILE", "UAT", "RELEASE")

    private fun stagesProblem(
        expectedPart: String,
        vararg stages: ExtraStage,
        stageOrder: List<String>? = null,
    ) = assertSingleProblem(
        expectedPart,
        configuration("a", buildChain = BuildChain(stageOrder = stageOrder, extraStages = stages.toList())),
    )

    @Test
    fun blankStageNameIsRefused() = stagesProblem("extra stage 1 has a blank name", ExtraStage(name = " "))

    @Test
    fun untrimmedStageNameIsRefused() = stagesProblem("'UAT ' has leading or trailing whitespace", ExtraStage(name = "UAT "))

    @Test
    fun duplicateStageNameIsRefused() = stagesProblem("'UAT' is used more than once", ExtraStage(name = "UAT"), ExtraStage(name = "UAT"))

    @Test
    fun reservedStageNameIsRefused() = stagesProblem("'RC' is reserved", ExtraStage(name = "RC"))

    @Test
    fun unknownParametersSourceIsRefused() =
        stagesProblem(
            "takes parameters from 'UAT', which is not COMPILE or RC",
            ExtraStage(name = "QA", parametersFrom = mapOf("UAT" to listOf("A"))),
        )

    @Test
    fun sourceAfterTheStageInTheDefaultOrderIsRefused() =
        stagesProblem("'RC', which does not come before it", ExtraStage(name = "UAT", parametersFrom = mapOf("RC" to listOf("A"))))

    @Test
    fun sourceAfterTheStageInAStageOrderIsRefused() =
        stagesProblem(
            "'RC', which does not come before it",
            ExtraStage(name = "UAT", parametersFrom = mapOf("RC" to listOf("A"))),
            stageOrder = listOf("COMPILE", "UAT", "RC", "RELEASE"),
        )

    @Test
    fun badParameterNameIsRefused() =
        stagesProblem(
            "parameter name 'A B' from 'COMPILE'",
            ExtraStage(name = "UAT", parametersFrom = mapOf("COMPILE" to listOf("A_B", "A B"))),
        )

    @Test
    fun parametersFromRcWithAFittingStageOrderIsAccepted() {
        val chain =
            BuildChain(
                stageOrder = listOf("COMPILE", "RC", "UAT", "RELEASE"),
                extraStages = listOf(ExtraStage(name = "UAT", parametersFrom = mapOf("RC" to listOf("A.b-1")))),
            )
        ComponentProvisioningProperties(listOf(configuration("a", buildChain = chain)))
    }

    @Test
    fun parametersFromCompileWithoutAStageOrderIsAccepted() {
        val chain = BuildChain(extraStages = listOf(ExtraStage(name = "UAT", parametersFrom = mapOf("COMPILE" to listOf("A")))))
        ComponentProvisioningProperties(listOf(configuration("a", buildChain = chain)))
    }

    @Test
    fun allProblemsAreReportedInOneMessage() {
        val problems =
            problemsOf(
                configuration("a", listOf(profile), listOf(RepositoryEntry(urlRegex = "("))),
                configuration("b", listOf(profile, Origin())),
            )
        assertEquals(3, problems.size, problems.toString())
    }

    private fun templateProblem(
        template: TemplateRef,
        expectedPart: String,
    ) = assertSingleProblem(expectedPart, configuration("a", repositories = listOf(RepositoryEntry(urlRegex = "x", template = template))))

    @Test
    fun validTemplatesAreAccepted() {
        val parameters = mapOf("_A1" to TemplateValue.COMPONENT_ID)
        val repositories =
            listOf(
                RepositoryEntry(urlRegex = "a.*", template = TemplateRef(gav = "g:a:1", parameters = parameters)),
                RepositoryEntry(template = TemplateRef(byLabel = mapOf("l" to TemplateSpec("g:a:1", parameters)))),
            )
        val properties = ComponentProvisioningProperties(listOf(configuration("a", repositories = repositories)))
        assertEquals(repositories, properties.configurations.single().repositories)
    }

    @Test
    fun templateWithNeitherGavNorByLabelIsRefused() = templateProblem(TemplateRef(), "exactly one of gav and byLabel")

    @Test
    fun templateWithBothGavAndByLabelIsRefused() =
        templateProblem(TemplateRef(gav = "g:a:1", byLabel = mapOf("l" to spec)), "exactly one of gav and byLabel")

    @Test
    fun emptyByLabelIsRefused() = templateProblem(TemplateRef(byLabel = emptyMap()), "byLabel is empty")

    @Test
    fun parametersWithByLabelAreRefused() =
        templateProblem(
            TemplateRef(parameters = mapOf("A" to TemplateValue.COMPONENT_ID), byLabel = mapOf("l" to spec)),
            "belong to each byLabel entry",
        )

    @Test
    fun malformedFixedGavIsRefused() {
        listOf("g:a", "g:a:1:2", "g::1", ":a:1", "g:a: 1", "plain").forEach {
            templateProblem(TemplateRef(gav = it), "gav '$it'")
        }
    }

    @Test
    fun malformedByLabelGavIsRefused() =
        templateProblem(TemplateRef(byLabel = mapOf("helm" to TemplateSpec("g:a"))), "label 'helm': gav 'g:a'")

    @Test
    fun invalidPlaceholderNameIsRefused() {
        listOf("1A", "A-B", "A B", "").forEach {
            templateProblem(TemplateRef(gav = "g:a:1", parameters = mapOf(it to TemplateValue.COMPONENT_ID)), "placeholder name '$it'")
        }
        templateProblem(
            TemplateRef(byLabel = mapOf("l" to TemplateSpec("g:a:1", mapOf("A-B" to TemplateValue.COMPONENT_ID)))),
            "label 'l': placeholder name 'A-B'",
        )
    }

    @Test
    fun templateProblemNamesConfigurationAndEntry() = templateProblem(TemplateRef(), "Configuration 'a': repository entry x")

    @Test
    fun templateBindsFromPlainStringAndBlockForms() {
        runner.withPropertyValues("spring.config.location=classpath:/template-forms.yaml").run { context ->
            val (plain, block, byLabel) = context
                .getBean(ComponentProvisioningProperties::class.java)
                .configurations
                .single()
                .repositories
            assertEquals(TemplateRef(gav = "g:plain:1"), plain.template)
            assertEquals(
                TemplateRef(gav = "g:block:1", parameters = mapOf("NAME" to TemplateValue.COMPONENT_NAME)),
                block.template,
            )
            assertEquals(
                TemplateRef(
                    byLabel =
                        mapOf(
                            "a" to TemplateSpec("g:a:1"),
                            "b" to TemplateSpec("g:b:1", mapOf("ID" to TemplateValue.COMPONENT_ID)),
                        ),
                ),
                byLabel.template,
            )
        }
    }

    @Test
    fun unknownFromValueFailsToLoad() {
        runner.withPropertyValues("spring.config.location=classpath:/template-unknown-from.yaml").run { context ->
            val failure = context.startupFailure!!
            val messages = generateSequence(failure) { it.cause }.mapNotNull { it.message }.joinToString("\n")
            assertTrue(messages.contains("componentTitle"), messages)
        }
    }

    /** A configuration whose longest marker, with the template built from a GAV, is [length] characters long. */
    private fun configurationWithMarkerLength(
        length: Int,
        template: (String) -> TemplateRef,
    ): ProvisioningConfiguration {
        val shortest = ProvisioningMarker("0".repeat(36), "a", 1, "g:a:1", "0".repeat(ProvisioningMarker.HASH_LENGTH)).format().length
        val gav = "g:a:1" + "1".repeat(length - shortest)
        return configuration("a", repositories = listOf(RepositoryEntry(template = template(gav))))
    }

    @Test
    fun markerOfExactlyTheLimitIsAccepted() {
        val configuration = configurationWithMarkerLength(ProvisioningMarker.MAX_LENGTH) { TemplateRef(gav = it) }
        assertEquals(1, ComponentProvisioningProperties(listOf(configuration)).configurations.size)
    }

    @Test
    fun markerOneCharacterOverTheLimitIsRefused() {
        val configuration = configurationWithMarkerLength(ProvisioningMarker.MAX_LENGTH + 1) { TemplateRef(gav = it) }
        assertSingleProblem("Configuration 'a': the longest marker is ${ProvisioningMarker.MAX_LENGTH + 1} characters", configuration)
    }

    @Test
    fun longGavUnderByLabelIsCounted() {
        val configuration =
            configurationWithMarkerLength(ProvisioningMarker.MAX_LENGTH + 1) {
                TemplateRef(byLabel = mapOf("short" to spec, "long" to TemplateSpec(it)))
            }
        assertSingleProblem("the limit is ${ProvisioningMarker.MAX_LENGTH}", configuration)
    }

    @Test
    fun versionZeroAndNormalIdAreAccepted() {
        val properties = ComponentProvisioningProperties(listOf(configuration("regular-1", version = 0)))
        assertEquals(1, properties.configurations.size)
    }

    @Test
    fun blankIdIsRefused() = assertSingleProblem("Configuration '': id must not be blank", configuration(""))

    @Test
    fun idWithSpaceIsRefused() =
        assertSingleProblem("Configuration 'a b': id must not be blank or contain whitespace", configuration("a b"))

    @Test
    fun negativeVersionIsRefused() = assertSingleProblem("Configuration 'a': version must be 0 or more", configuration("a", version = -1))

    @Test
    fun longIdWithoutRepositoryEntriesIsRefused() {
        val id = "a".repeat(ProvisioningMarker.MAX_LENGTH)
        assertSingleProblem("Configuration '$id': the longest marker is", configuration(id))
    }
}
