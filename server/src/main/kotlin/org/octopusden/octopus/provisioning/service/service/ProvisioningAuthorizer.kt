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
    private val allowedParentProjects = properties.allowedTargets.buildChainParentProjects.toSet()

    /**
     * Checks, in this order, that the caller holds the provisioning permission and that the components registry
     * lets the caller edit the component. The registry is called only after the permission check, with the
     * caller's [bearerToken].
     *
     * @return the component as the registry returned it
     * @throws ProvisioningException with [ErrorCode.FORBIDDEN] when a check fails, or
     *   [ErrorCode.COMPONENT_NOT_FOUND] when the registry does not know the component
     */
    fun authorize(
        componentId: String,
        bearerToken: String,
    ): ComponentDetail {
        if (!permissionEvaluator.canProvision()) forbidden("The caller lacks the permission to provision components")
        val component = componentsRegistryClient.getComponent(componentId, bearerToken)
        if (component.canEdit != true) forbidden("The caller may not edit component '$componentId'")
        return component
    }

    /**
     * Checks that [parentProjectId], the build chain parent project in effect, is allowed. The ids are compared
     * exactly, including case, as teamcity-automation does.
     *
     * @throws ProvisioningException with [ErrorCode.FORBIDDEN] when it is not
     */
    fun authorizeBuildChainParent(parentProjectId: String) {
        if (parentProjectId !in allowedParentProjects) {
            forbidden(
                "Build chain parent project '$parentProjectId' is not in the allowed parent projects; " +
                    "ids are compared exactly, including case",
            )
        }
    }

    private fun forbidden(message: String): Nothing = throw ProvisioningException(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN, message)
}
