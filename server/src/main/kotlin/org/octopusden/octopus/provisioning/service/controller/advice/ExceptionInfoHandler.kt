package org.octopusden.octopus.provisioning.service.controller.advice

import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.service.ProvisioningException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class ExceptionInfoHandler {
    /**
     * Spring's own exceptions (unknown path, wrong method, unsupported media type) implement
     * [ErrorResponse] and carry their status and headers, such as `Allow` on a 405; only the rest is
     * a server error.
     */
    @ExceptionHandler(Exception::class)
    fun handleUnexpected(e: Exception): ResponseEntity<ProblemDetail> {
        if (e is ErrorResponse) {
            return ResponseEntity
                .status(e.statusCode)
                .headers(e.headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(e.body)
        }
        log.error(e.message, e)
        // The exception text can carry an upstream system's URL and response body; it stays in the log.
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, INTERNAL_ERROR_MESSAGE)
    }

    @ExceptionHandler(ProvisioningException::class)
    fun handleProvisioning(e: ProvisioningException): ResponseEntity<ProblemDetail> = problem(e.status, e.errorCode, e.message)

    private fun problem(
        status: HttpStatus,
        errorCode: ErrorCode,
        detail: String?,
    ): ResponseEntity<ProblemDetail> {
        val problem = ProblemDetail.forStatusAndDetail(status, detail)
        problem.setProperty("errorCode", errorCode)
        return ResponseEntity
            .status(status)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }

    private companion object {
        const val INTERNAL_ERROR_MESSAGE = "Internal server error; the service log has the details"
        val log = LoggerFactory.getLogger(ExceptionInfoHandler::class.java)
    }
}
