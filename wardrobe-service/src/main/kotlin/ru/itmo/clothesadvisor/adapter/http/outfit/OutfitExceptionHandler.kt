package ru.itmo.clothesadvisor.adapter.http.outfit

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice
import ru.itmo.clothesadvisor.adapter.http.ai.AiOutfitController
import ru.itmo.clothesadvisor.domain.ai.AiSelectionException
import ru.itmo.clothesadvisor.adapter.outfit.InvalidOutfitRequestException
import ru.itmo.clothesadvisor.adapter.rating.RatingConflictException
import ru.itmo.clothesadvisor.adapter.file.PhotoStorageUnavailableException

@RestControllerAdvice(
    assignableTypes =
        [
            OutfitController::class,
            StylistOutfitController::class,
            AdminOutfitController::class,
            AiOutfitController::class,
        ],
)
internal class OutfitExceptionHandler {
    @ExceptionHandler(AiSelectionException::class)
    fun aiFailure(error: AiSelectionException): ResponseEntity<Void> =
        ResponseEntity.status(error.status).build()

    @ExceptionHandler(PhotoStorageUnavailableException::class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    fun storageUnavailable() = Unit

    @ExceptionHandler(InvalidOutfitRequestException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun invalidRequest() = Unit

    @ExceptionHandler(
        DataIntegrityViolationException::class,
        OptimisticLockingFailureException::class,
        RatingConflictException::class,
    )
    @ResponseStatus(HttpStatus.CONFLICT)
    fun conflict() = Unit
}
