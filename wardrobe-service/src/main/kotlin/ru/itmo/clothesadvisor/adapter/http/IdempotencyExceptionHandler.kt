package ru.itmo.clothesadvisor.adapter.http

import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyException

@RestControllerAdvice
internal class IdempotencyExceptionHandler {
    @ExceptionHandler(IdempotencyException::class)
    fun handle(error: IdempotencyException): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(error.status).body(ApiErrorResponse(error.code))
}
