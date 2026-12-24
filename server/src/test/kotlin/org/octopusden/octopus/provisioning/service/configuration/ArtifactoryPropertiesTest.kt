package org.octopusden.octopus.provisioning.service.configuration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration

class ArtifactoryPropertiesTest {
    @Configuration
    @EnableConfigurationProperties(ArtifactoryProperties::class)
    class TestConfig

    private val settings =
        mapOf(
            "artifactory.url" to "https://artifactory.example.com",
            "artifactory.repository" to "templates",
            "artifactory.token" to "secret",
        )

    private fun runner(vararg overrides: Pair<String, String>) =
        ApplicationContextRunner()
            .withUserConfiguration(TestConfig::class.java)
            .withPropertyValues(*(settings + overrides).map { "${it.key}=${it.value}" }.toTypedArray())

    @Test
    fun bindsAllThreeSettings() {
        runner().run { context ->
            assertNull(context.startupFailure)
            val properties = context.getBean(ArtifactoryProperties::class.java)
            assertEquals("https://artifactory.example.com", properties.url)
            assertEquals("templates", properties.repository)
            assertEquals("secret", properties.token)
        }
    }

    @Test
    fun missingSettingsFailStartup() {
        ApplicationContextRunner().withUserConfiguration(TestConfig::class.java).run { context ->
            assertNotNull(context.startupFailure)
        }
    }

    @Test
    fun blankUrlFailsStartup() {
        runner("artifactory.url" to " ").run { assertNotNull(it.startupFailure) }
    }

    @Test
    fun blankRepositoryFailsStartup() {
        runner("artifactory.repository" to " ").run { assertNotNull(it.startupFailure) }
    }

    @Test
    fun blankTokenFailsStartup() {
        runner("artifactory.token" to " ").run { assertNotNull(it.startupFailure) }
    }
}
