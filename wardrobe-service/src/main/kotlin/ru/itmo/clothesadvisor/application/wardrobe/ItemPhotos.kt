package ru.itmo.clothesadvisor.application.wardrobe

import ru.itmo.clothesadvisor.application.port.wardrobe.PhotoContents
import ru.itmo.clothesadvisor.application.port.wardrobe.PhotoMetadata

import java.time.Instant
import java.util.UUID
import ru.itmo.clothesadvisor.domain.EntityNotFoundException

internal data class InspectedPhoto(val fileId: UUID, val contentType: String, val bytes: ByteArray)
internal data class StoredPhoto(val fileId: UUID, val contentType: String, val sizeBytes: Long)
internal data class ItemPhoto(val id: Long, val itemId: Long, val file: StoredPhoto, val createdAt: Instant)
internal data class PhotoContent(val contentType: String, val bytes: ByteArray)

internal class ItemPhotos(private val metadata: PhotoMetadata, private val contents: PhotoContents) {
    suspend fun uploadForAddition(ownerId: Long, itemId: Long, files: List<ByteArray>): List<StoredPhoto> {
        val existing = metadata.countOwned(ownerId, itemId)
        val inspected = contents.inspect(files, allowEmpty = false)
        PhotoLimits.requireCapacity(existing, inspected.size)
        return contents.upload(inspected)
    }

    suspend fun download(ownerId: Long, itemId: Long, photoId: Long): PhotoContent {
        val snapshot = metadata.snapshot(ownerId, itemId, photoId)
        val bytes = contents.get(snapshot.file)
        val current = metadata.snapshot(ownerId, itemId, photoId)
        if (current.file.fileId != snapshot.file.fileId) {
            throw EntityNotFoundException()
        }
        return PhotoContent(snapshot.file.contentType, bytes)
    }
}
