package org.octopusden.octopus.provisioning.common.dto.error

/** The codes clients branch on, carried in the `errorCode` member of a problem response. */
enum class ErrorCode {
    INVALID_REQUEST,
    CONFIGURATION_NOT_FOUND,
    COMPONENT_NOT_FOUND,
    TEMPLATE_NOT_FOUND,
    TEMPLATE_INVALID,
    REPOSITORY_EXISTS,
    REPOSITORY_CONFLICT,
    VCS_FACADE_ERROR,
    BUILD_CHAIN_CONFLICT,
    TEAMCITY_AUTOMATION_ERROR,
    FORBIDDEN,
    INTERNAL_ERROR,
}
