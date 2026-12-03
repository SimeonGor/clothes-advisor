package ru.itmo.clothesadvisor.adapter.http.wardrobe

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice
import ru.itmo.clothesadvisor.domain.wardrobe.PhotoRequestException
import ru.itmo.clothesadvisor.domain.wardrobe.PhotoRequestFailure
import ru.itmo.clothesadvisor.adapter.wardrobe.UnknownWardrobeCategoryException
import ru.itmo.clothesadvisor.adapter.file.PhotoStorageUnavailableException

@RestControllerAdvice(
    assignableTypes =
        [
            WardrobeItemController::class,
            WardrobeItemPhotoController::class,
            StylistWardrobeController::class,
            AdminWardrobeController::class,
        ],
)
internal class WardrobeItemExceptionHandler {
    @ExceptionHandler(PhotoRequestException::class)
    fun invalidPhoto(error: PhotoRequestException): ResponseEntity<Void> =
        ResponseEntity.status(error.failure.httpStatus).build()

    @ExceptionHandler(PhotoStorageUnavailableException::class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    fun storageUnavailable() = Unit

    @ExceptionHandler(UnknownWardrobeCategoryException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun invalidCategory() = Unit

    @ExceptionHandler(
        OptimisticLockingFailureException::class,
        DataIntegrityViolationException::class,
    )
    @ResponseStatus(HttpStatus.CONFLICT)
    fun conflict() = Unit
}

private val PhotoRequestFailure.httpStatus: HttpStatus
    get() = when (this) {
        PhotoRequestFailure.INVALID_REQUEST -> HttpStatus.BAD_REQUEST
        PhotoRequestFailure.FILE_TOO_LARGE -> HttpStatus.PAYLOAD_TOO_LARGE
        PhotoRequestFailure.UNSUPPORTED_FORMAT -> HttpStatus.UNSUPPORTED_MEDIA_TYPE
        PhotoRequestFailure.CAPACITY_EXCEEDED -> HttpStatus.CONFLICT
    }
