package org.octopusden.octopus.provisioning.service.configuration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration

class TechnicalAccountPropertiesTest {
    @Configuration
    @EnableConfigurationProperties(TechnicalAccountProperties::class)
    class TestConfig

    private val settings =
        mapOf(
            "technical-account.username" to "user",
            "technical-account.password" to "secret",
        )

    private fun runner(vararg overrides: Pair<String, String>) =
        ApplicationContextRunner()
            .withUserConfiguration(TestConfig::class.java)
            .withPropertyValues(*(settings + overrides).map { "${it.key}=${it.value}" }.toTypedArray())

    @Test
    fun bindsBothSettings() {
        runner().run { context ->
            assertNull(context.startupFailure)
            val properties = context.getBean(TechnicalAccountProperties::class.java)
            assertEquals("user", properties.username)
            assertEquals("secret", properties.password)
        }
    }

    @Test
    fun missingSettingsFailStartup() {
        ApplicationContextRunner().withUserConfiguration(TestConfig::class.java).run { context ->
            assertNotNull(context.startupFailure)
        }
    }

    @Test
    fun blankUsernameFailsStartup() {
        runner("technical-account.username" to " ").run { assertNotNull(it.startupFailure) }
    }

    @Test
    fun blankPasswordFailsStartup() {
        runner("technical-account.password" to " ").run { assertNotNull(it.startupFailure) }
    }
}
