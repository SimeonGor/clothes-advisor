package ru.itmo.clothesadvisor.fileservice.adapter.image

import java.io.IOException
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream
import org.springframework.stereotype.Component
import ru.itmo.clothesadvisor.fileservice.adapter.blockingPhotoOperation
import ru.itmo.clothesadvisor.fileservice.application.port.PhotoInspector
import ru.itmo.clothesadvisor.fileservice.domain.InvalidPhotoException
import ru.itmo.clothesadvisor.fileservice.domain.PhotoDetails
import ru.itmo.clothesadvisor.fileservice.domain.PhotoFormat

@Component
internal class ImageIoPhotoInspector : PhotoInspector {
    override suspend fun inspect(bytes: ByteArray): PhotoDetails = blockingPhotoOperation {
        try {
            MemoryCacheImageInputStream(bytes.inputStream()).use { input ->
                val readers = ImageIO.getImageReaders(input)
                if (!readers.hasNext()) throw InvalidPhotoException()
                val reader = readers.next()
                try {
                    val format = PhotoFormat.fromFormatName(reader.formatName)
                    reader.input = input
                    PhotoDetails(format, reader.getWidth(0), reader.getHeight(0))
                } finally {
                    reader.dispose()
                }
            }
        } catch (_: IOException) {
            throw InvalidPhotoException()
        }
    }
}
