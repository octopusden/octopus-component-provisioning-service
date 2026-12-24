package org.octopusden.octopus.provisioning.service.exception

import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.springframework.http.HttpStatus

/** A failure the API reports to the client with the given HTTP status and error code. */
class ProvisioningException(
    val status: HttpStatus,
    val errorCode: ErrorCode,
    message: String,
) : RuntimeException(message)
