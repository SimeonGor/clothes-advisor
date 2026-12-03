package ru.itmo.clothesadvisor.adapter.http.preferences

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice(assignableTypes = [StylePreferencesController::class])
internal class StylePreferencesExceptionHandler {
    @ExceptionHandler(
        OptimisticLockingFailureException::class,
        DataIntegrityViolationException::class,
    )
    @ResponseStatus(HttpStatus.CONFLICT)
    fun conflict() = Unit
}
