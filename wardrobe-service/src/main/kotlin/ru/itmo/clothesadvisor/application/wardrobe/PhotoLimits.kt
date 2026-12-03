package ru.itmo.clothesadvisor.application.wardrobe

import ru.itmo.clothesadvisor.domain.wardrobe.PhotoRequestException
import ru.itmo.clothesadvisor.domain.wardrobe.PhotoRequestFailure

internal object PhotoLimits {
    const val MAX_BYTES = 10_000_000
    const val MAX_COUNT = 5

    fun requireCapacity(existing: Long, additional: Int) {
        if (existing + additional > MAX_COUNT) throw PhotoRequestException(PhotoRequestFailure.CAPACITY_EXCEEDED)
    }

    fun requireBatch(count: Int, allowEmpty: Boolean) {
        if (count > MAX_COUNT || (!allowEmpty && count == 0)) throw PhotoRequestException(PhotoRequestFailure.INVALID_REQUEST)
    }

    fun requireBytes(size: Int) {
        if (size > MAX_BYTES) throw PhotoRequestException(PhotoRequestFailure.FILE_TOO_LARGE)
        if (size == 0) throw PhotoRequestException(PhotoRequestFailure.INVALID_REQUEST)
    }

    fun contentType(format: String): String = when (format.lowercase()) {
        "jpeg", "jpg" -> "image/jpeg"
        "png" -> "image/png"
        else -> throw PhotoRequestException(PhotoRequestFailure.UNSUPPORTED_FORMAT)
    }

    fun requireDimensions(width: Int, height: Int) {
        if (width <= 0 || height <= 0) throw PhotoRequestException(PhotoRequestFailure.INVALID_REQUEST)
    }
}
