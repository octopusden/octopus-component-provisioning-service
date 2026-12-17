package org.octopusden.octopus.provisioning.service.configuration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration

class VcsFacadePropertiesTest {
    @Configuration
    @EnableConfigurationProperties(VcsFacadeProperties::class)
    class TestConfig

    private val runner = ApplicationContextRunner().withUserConfiguration(TestConfig::class.java)

    @Test
    fun bindsTheUrl() {
        runner.withPropertyValues("vcs-facade.url=https://vcs-facade.example.com").run { context ->
            assertNull(context.startupFailure)
            assertEquals("https://vcs-facade.example.com", context.getBean(VcsFacadeProperties::class.java).url)
        }
    }

    @Test
    fun missingUrlFailsStartup() {
        runner.run { assertNotNull(it.startupFailure) }
    }

    @Test
    fun blankUrlFailsStartup() {
        runner.withPropertyValues("vcs-facade.url= ").run { assertNotNull(it.startupFailure) }
    }
}
