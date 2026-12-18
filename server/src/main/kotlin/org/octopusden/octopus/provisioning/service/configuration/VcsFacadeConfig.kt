package org.octopusden.octopus.provisioning.service.configuration

import org.octopusden.octopus.vcsfacade.client.VcsFacadeClient
import org.octopusden.octopus.vcsfacade.client.impl.ClassicVcsFacadeClient
import org.octopusden.octopus.vcsfacade.client.impl.VcsFacadeClientParametersProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class VcsFacadeConfig {
    @Bean
    fun vcsFacadeClient(
        vcsFacadeProperties: VcsFacadeProperties,
        technicalAccount: TechnicalAccountProperties,
    ): VcsFacadeClient = ClassicVcsFacadeClient(vcsFacadeParameters(vcsFacadeProperties, technicalAccount))

    /** Calls vcs-facade as the technical account; a read is retried for up to [READ_RETRY_MILLIS]. */
    internal fun vcsFacadeParameters(
        vcsFacadeProperties: VcsFacadeProperties,
        technicalAccount: TechnicalAccountProperties,
    ): VcsFacadeClientParametersProvider =
        object : VcsFacadeClientParametersProvider {
            override fun getApiUrl(): String = vcsFacadeProperties.url

            override fun getTimeRetryInMillis(): Int = READ_RETRY_MILLIS

            override fun getBasicCredentials(): String = "${technicalAccount.username}:${technicalAccount.password}"
        }

    private companion object {
        const val READ_RETRY_MILLIS = 60_000
    }
}
