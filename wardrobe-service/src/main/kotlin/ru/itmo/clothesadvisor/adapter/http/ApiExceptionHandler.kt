package ru.itmo.clothesadvisor.adapter.http

import jakarta.validation.ConstraintViolationException
import org.springframework.core.io.buffer.DataBufferLimitException
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.bind.support.WebExchangeBindException
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.server.ServerWebInputException
import ru.itmo.clothesadvisor.domain.AccessDeniedException
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.access.AccountUnavailableException

@RestControllerAdvice
internal class ApiExceptionHandler {
    @ExceptionHandler(AccountUnavailableException::class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    fun accountUnavailable() = Unit

    @ExceptionHandler(EntityNotFoundException::class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    fun notFound() = Unit

    @ExceptionHandler(DataBufferLimitException::class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    fun uploadTooLarge() = Unit

    @ExceptionHandler(AccessDeniedException::class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    fun forbidden() = ApiErrorResponse("forbidden")

    @ExceptionHandler(
        WebExchangeBindException::class,
        ServerWebInputException::class,
        HandlerMethodValidationException::class,
        ConstraintViolationException::class,
    )
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun invalidRequest() = ApiErrorResponse("invalid_request")
}
