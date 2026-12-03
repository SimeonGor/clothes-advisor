package ru.itmo.clothesadvisor.fileservice.domain

internal const val MAX_PHOTO_BYTES = 10_000_000

internal fun validatePhotoSize(bytes: ByteArray) {
    if (bytes.size !in 1..MAX_PHOTO_BYTES) throw InvalidPhotoException()
}

internal enum class PhotoFormat(val contentType: String) {
    JPEG("image/jpeg"),
    PNG("image/png");

    companion object {
        fun fromFormatName(name: String): PhotoFormat = when (name.lowercase()) {
            "jpeg", "jpg" -> JPEG
            "png" -> PNG
            else -> throw InvalidPhotoException()
        }
    }
}

internal data class PhotoDetails(val format: PhotoFormat, val width: Int, val height: Int) {
    fun contentType(declaredContentType: String): String {
        if (width <= 0 || height <= 0) throw InvalidPhotoException()
        if (declaredContentType.lowercase() != format.contentType) throw InvalidPhotoException()
        return format.contentType
    }
}

internal class InvalidPhotoException : RuntimeException()
