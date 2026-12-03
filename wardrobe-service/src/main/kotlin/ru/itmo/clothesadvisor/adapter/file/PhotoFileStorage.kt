package ru.itmo.clothesadvisor.adapter.file

import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.stereotype.Component
import ru.itmo.clothesadvisor.application.wardrobe.InspectedPhoto
import ru.itmo.clothesadvisor.application.port.wardrobe.PhotoContents
import ru.itmo.clothesadvisor.application.wardrobe.StoredPhoto

@Component
internal class PhotoFileStorage(private val files: PhotoFiles) : PhotoContents {
    override fun inspect(files: List<ByteArray>, allowEmpty: Boolean): List<InspectedPhoto> =
        validatePhotos(files, allowEmpty)

    override suspend fun upload(photos: List<InspectedPhoto>): List<StoredPhoto> = photos.map { photo ->
        val created = files.put(photo.fileId, photo.contentType, photo.bytes).awaitSingleOrNull()
            ?: throw PhotoStorageUnavailableException()
        StoredPhoto(created.fileId, created.contentType, created.sizeBytes)
    }

    override suspend fun get(photo: StoredPhoto): ByteArray =
        files.get(photo.fileId, photo.contentType, photo.sizeBytes).awaitSingleOrNull()
            ?: throw PhotoStorageUnavailableException()
}
