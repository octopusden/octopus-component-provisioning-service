package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.client.ComponentsRegistryClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.security.ProvisioningPermissionEvaluator
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class ProvisioningAuthorizer(
    private val permissionEvaluator: ProvisioningPermissionEvaluator,
    private val componentsRegistryClient: ComponentsRegistryClient,
    properties: ComponentProvisioningProperties,
) {
    private val allowedGroups = properties.allowedTargets.repositoryGroups.map { it.lowercase() }
    private val allowedParentProjects = properties.allowedTargets.buildChainParentProjects.map { it.lowercase() }

    /**
     * Checks, in this order, that the caller holds the provisioning permission, that the components registry lets
     * the caller edit the component, and that every repository URL is in an allowed group. The registry is called
     * only after the permission check, with the caller's [bearerToken]. [repositoryUrls] is evaluated for the fetched
     * component, after the edit check.
     *
     * @return the component as the registry returned it
     * @throws ProvisioningException with [ErrorCode.FORBIDDEN] when a check fails, or
     *   [ErrorCode.COMPONENT_NOT_FOUND] when the registry does not know the component
     */
    fun authorize(
        componentId: String,
        bearerToken: String,
        repositoryUrls: (ComponentDetail) -> List<String>,
    ): ComponentDetail {
        if (!permissionEvaluator.canProvision()) forbidden("The caller lacks the permission to provision components")
        val component = componentsRegistryClient.getComponent(componentId, bearerToken)
        if (component.canEdit != true) forbidden("The caller may not edit component '$componentId'")
        repositoryUrls(component).forEach { url ->
            if (repositoryGroup(url) !in allowedGroups) forbidden("Repository '$url' is not in an allowed group")
        }
        return component
    }

    /**
     * Checks that [parentProjectId], the build chain parent project in effect, is allowed.
     *
     * @throws ProvisioningException with [ErrorCode.FORBIDDEN] when it is not
     */
    fun authorizeBuildChainParent(parentProjectId: String) {
        if (parentProjectId.lowercase() !in allowedParentProjects) {
            forbidden("Build chain parent project '$parentProjectId' is not allowed")
        }
    }

    /**
     * The project or organisation of an SSH URL, `ssh://git@host[:port]/GROUP/repo.git` or `git@host:GROUP/repo.git`,
     * resolved as vcs-facade does: every path segment before the repository name (so `team/sub`), after dropping a
     * leading `scm/` (Bitbucket). The URL must end in `.git`. The VCS type is unknown here, so a Gitea organisation
     * named `scm` cannot be told apart.
     */
    private fun repositoryGroup(url: String): String? =
        SSH_URL
            .matchEntire(url.lowercase())
            ?.groupValues
            ?.get(1)
            ?.trimEnd('/')

    private fun forbidden(message: String): Nothing = throw ProvisioningException(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN, message)

    private companion object {
        // `ssh://user@host[:port]/PATH`, or scp-like `user@host:PATH`, where a number after the colon is part of the path
        val SSH_URL = Regex("""(?:ssh://[^/@]+@[^/:]+(?::\d+)?/|[^/@:]+@[^/:]+:)(?:scm/)?((?:[^/]+/)+)[^/]+\.git""")
    }
}
