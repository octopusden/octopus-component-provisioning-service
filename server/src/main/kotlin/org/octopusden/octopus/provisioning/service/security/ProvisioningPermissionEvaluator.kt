package org.octopusden.octopus.provisioning.service.security

import org.octopusden.cloud.commons.security.BasePermissionEvaluator
import org.octopusden.cloud.commons.security.SecurityService
import org.springframework.stereotype.Component

/** Looks up the permissions of the current caller, as mapped from their roles by `octopus-security.roles`. */
@Component
class ProvisioningPermissionEvaluator(
    securityService: SecurityService,
) : BasePermissionEvaluator(securityService) {
    fun canProvision(): Boolean = hasPermission(PROVISION_COMPONENTS)

    companion object {
        const val PROVISION_COMPONENTS = "PROVISION_COMPONENTS"
    }
}
