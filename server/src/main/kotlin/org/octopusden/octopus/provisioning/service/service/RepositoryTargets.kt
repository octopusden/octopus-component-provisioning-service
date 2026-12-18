package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.RepositoryTarget
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class RepositoryTargets(
    private val configurationService: ProvisioningConfigurationService,
) {
    /**
     * The repositories of [component], one per distinct VCS URL in order of first appearance, with the template and
     * `useExisting` from [configuration] and [request]. The fixed `useExisting` of an entry wins over the request.
     *
     * @throws ProvisioningException with [ErrorCode.INVALID_REQUEST] when a URL has no branch or several branches, or
     * when [request] names a repository that is not one of the component's
     */
    fun of(
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
        request: ProvisioningRequest,
    ): List<RepositoryTarget> {
        val byUrl = component.vcsEntries().groupBy { it.vcsPath }
        request.repositories.firstOrNull { it.url !in byUrl }?.let {
            invalid("Repository ${it.url} is not one of the component's repositories in the components registry")
        }
        return byUrl.map { (url, roots) ->
            val branches = roots.map { it.branch }.distinct()
            if (branches.size > 1) invalid("Repository $url has several branches in the components registry: $branches")
            val branch = branches.single() ?: invalid("Repository $url has no branch in the components registry")
            val entry = configurationService.findEntry(url, configuration.repositories)
            RepositoryTarget(
                url = url,
                branch = branch,
                useExisting = entry?.useExisting ?: request.repositories.find { it.url == url }?.useExisting ?: false,
                template = entry?.template,
            )
        }
    }

    private fun invalid(message: String): Nothing =
        throw ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, message)
}
