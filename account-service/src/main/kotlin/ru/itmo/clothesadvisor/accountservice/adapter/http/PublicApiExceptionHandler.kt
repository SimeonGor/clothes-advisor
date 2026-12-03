package ru.itmo.clothesadvisor.accountservice.adapter.http

import jakarta.validation.ConstraintViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.server.ServerWebInputException
import ru.itmo.clothesadvisor.accountservice.adapter.http.access.StylistAccessController
import ru.itmo.clothesadvisor.accountservice.adapter.http.access.StylistClientController
import ru.itmo.clothesadvisor.accountservice.adapter.http.user.AdminUserController
import ru.itmo.clothesadvisor.accountservice.adapter.http.user.StylistDirectoryController
import ru.itmo.clothesadvisor.accountservice.adapter.http.auth.AuthController
import ru.itmo.clothesadvisor.accountservice.config.AccountAuthenticationUnavailableException
import ru.itmo.clothesadvisor.accountservice.adapter.http.auth.InvalidCredentialsException
import ru.itmo.clothesadvisor.accountservice.domain.AccessDeniedException
import ru.itmo.clothesadvisor.accountservice.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.accountservice.adapter.http.user.AdminUserConflictException

@RestControllerAdvice(assignableTypes = [
    AdminUserController::class, StylistAccessController::class, StylistClientController::class,
    AuthController::class, StylistDirectoryController::class,
])
internal class PublicApiExceptionHandler {
    @ExceptionHandler(InvalidCredentialsException::class)
    fun unauthorized(): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(401).header("WWW-Authenticate", "Bearer")
            .header("Cache-Control", "no-store").body(ApiErrorResponse("unauthorized"))

    @ExceptionHandler(AccountAuthenticationUnavailableException::class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    fun unavailable() = ApiErrorResponse("service_unavailable")

    @ExceptionHandler(EntityNotFoundException::class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    fun notFound() = Unit

    @ExceptionHandler(AdminUserConflictException::class, OptimisticLockingFailureException::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun conflict() = Unit

    @ExceptionHandler(AccessDeniedException::class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    fun forbidden() = ApiErrorResponse("forbidden")

    @ExceptionHandler(
        InvalidRequestException::class,
        ServerWebInputException::class,
        HandlerMethodValidationException::class,
        ConstraintViolationException::class,
    )
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun invalidRequest() = ApiErrorResponse("invalid_request")
}
