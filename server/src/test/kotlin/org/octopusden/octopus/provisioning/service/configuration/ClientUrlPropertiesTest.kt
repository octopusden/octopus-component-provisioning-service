package org.octopusden.octopus.provisioning.service.configuration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration

class ClientUrlPropertiesTest {
    @Configuration
    @EnableConfigurationProperties(
        TeamcityAutomationServiceProperties::class,
        ComponentsRegistryProperties::class,
    )
    class TestConfig

    private val runner =
        ApplicationContextRunner()
            .withUserConfiguration(TestConfig::class.java)
            .withPropertyValues(
                "components-registry.url=https://registry.example.com",
                "teamcity-automation-service.url=https://automation.example.com",
            )

    @Test
    fun missingAutomationUrlFailsStartup() {
        ApplicationContextRunner()
            .withUserConfiguration(TestConfig::class.java)
            .withPropertyValues("components-registry.url=https://registry.example.com")
            .run { assertNotNull(it.startupFailure) }
    }

    @Test
    fun blankAutomationUrlFailsStartup() {
        runner.withPropertyValues("teamcity-automation-service.url= ").run { assertNotNull(it.startupFailure) }
    }

    @Test
    fun missingRegistryUrlFailsStartup() {
        ApplicationContextRunner()
            .withUserConfiguration(TestConfig::class.java)
            .withPropertyValues("teamcity-automation-service.url=https://automation.example.com")
            .run { context -> assertNotNull(context.startupFailure) }
    }

    @Test
    fun bindsFromTopLevelKeys() {
        runner
            .withPropertyValues(
                "teamcity-automation-service.url=https://automation.example.com",
                "components-registry.url=https://registry.example.com",
            ).run { context ->
                assertEquals(
                    "https://automation.example.com",
                    context.getBean(TeamcityAutomationServiceProperties::class.java).url,
                )
                assertEquals("https://registry.example.com", context.getBean(ComponentsRegistryProperties::class.java).url)
            }
    }

    @Test
    fun unknownSubkeysAreIgnored() {
        runner
            .withPropertyValues(
                "components-registry.url=https://registry.example.com",
                "components-registry.vcs.something=x",
            ).run { context ->
                assertNull(context.startupFailure)
                assertEquals("https://registry.example.com", context.getBean(ComponentsRegistryProperties::class.java).url)
            }
    }
}
