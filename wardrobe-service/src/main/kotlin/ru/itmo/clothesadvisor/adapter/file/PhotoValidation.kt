package ru.itmo.clothesadvisor.adapter.file

import java.io.IOException
import java.util.UUID
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream
import ru.itmo.clothesadvisor.domain.wardrobe.PhotoRequestException
import ru.itmo.clothesadvisor.domain.wardrobe.PhotoRequestFailure
import ru.itmo.clothesadvisor.application.wardrobe.PhotoLimits
import ru.itmo.clothesadvisor.application.wardrobe.InspectedPhoto

internal const val MAX_PHOTO_BYTES = PhotoLimits.MAX_BYTES
internal const val MAX_ITEM_PHOTOS = PhotoLimits.MAX_COUNT

internal fun validatePhotos(files: List<ByteArray>, allowEmpty: Boolean): List<InspectedPhoto> {
    PhotoLimits.requireBatch(files.size, allowEmpty)
    return files.map { bytes ->
        PhotoLimits.requireBytes(bytes.size)
        try {
            val contentType =
                MemoryCacheImageInputStream(bytes.inputStream()).use { input ->
                    val readers = ImageIO.getImageReaders(input)
                    if (!readers.hasNext()) {
                        throw PhotoRequestException(PhotoRequestFailure.INVALID_REQUEST)
                    }
                    val reader = readers.next()
                    try {
                        val type = PhotoLimits.contentType(reader.formatName)
                        reader.input = input
                        PhotoLimits.requireDimensions(reader.getWidth(0), reader.getHeight(0))
                        type
                    } finally {
                        reader.dispose()
                    }
                }
            InspectedPhoto(UUID.randomUUID(), contentType, bytes)
        } catch (_: IOException) {
            throw PhotoRequestException(PhotoRequestFailure.INVALID_REQUEST)
        }
    }
}
