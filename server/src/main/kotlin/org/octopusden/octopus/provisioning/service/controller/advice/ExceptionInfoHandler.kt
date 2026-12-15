package org.octopusden.octopus.provisioning.service.controller.advice

import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.slf4j.LoggerFactory
import org.springframework.beans.TypeMismatchException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class ExceptionInfoHandler {
    /**
     * Spring's own exceptions (unknown path, wrong method, unsupported media type) implement
     * [ErrorResponse] and carry their status and headers, such as `Allow` on a 405; only the rest is
     * a server error. Security exceptions are rethrown so that Spring Security answers 403 or 401.
     */
    @ExceptionHandler(Exception::class)
    fun handleUnexpected(e: Exception): ResponseEntity<ProblemDetail> {
        if (e is AccessDeniedException || e is AuthenticationException) {
            throw e
        }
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

    /** An unreadable body or an argument of the wrong type; neither is an [ErrorResponse] in Spring 6. */
    @ExceptionHandler(HttpMessageNotReadableException::class, TypeMismatchException::class)
    fun handleBadRequest(e: Exception): ResponseEntity<ProblemDetail> {
        log.warn("Bad request: {}", e.message)
        return problem(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, "Malformed or missing request body, or invalid request parameter")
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
