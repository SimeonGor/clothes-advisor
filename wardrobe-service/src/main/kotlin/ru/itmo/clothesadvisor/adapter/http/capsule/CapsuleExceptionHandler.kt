package ru.itmo.clothesadvisor.adapter.http.capsule

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice
import ru.itmo.clothesadvisor.adapter.capsule.InvalidCapsuleRequestException
import ru.itmo.clothesadvisor.adapter.http.ai.AiCapsuleController
import ru.itmo.clothesadvisor.domain.ai.AiSelectionException
import ru.itmo.clothesadvisor.adapter.file.PhotoStorageUnavailableException

@RestControllerAdvice(assignableTypes = [CapsuleController::class, AiCapsuleController::class])
internal class CapsuleExceptionHandler {
    @ExceptionHandler(AiSelectionException::class)
    fun aiFailure(error: AiSelectionException): ResponseEntity<Void> = ResponseEntity.status(error.status).build()

    @ExceptionHandler(PhotoStorageUnavailableException::class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    fun storageUnavailable() = Unit

    @ExceptionHandler(InvalidCapsuleRequestException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun invalid() = Unit

    @ExceptionHandler(DataIntegrityViolationException::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun conflict() = Unit
}
