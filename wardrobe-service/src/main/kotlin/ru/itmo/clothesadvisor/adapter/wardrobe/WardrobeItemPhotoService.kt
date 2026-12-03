package ru.itmo.clothesadvisor.adapter.wardrobe

import kotlinx.coroutines.runBlocking
import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.application.wardrobe.ItemPhoto
import ru.itmo.clothesadvisor.application.wardrobe.ItemPhotos
import ru.itmo.clothesadvisor.application.port.wardrobe.PhotoContents
import ru.itmo.clothesadvisor.application.port.wardrobe.PhotoMetadata
import ru.itmo.clothesadvisor.application.wardrobe.guardedDownload
import ru.itmo.clothesadvisor.adapter.http.wardrobe.WardrobeItemPhotoContent
import ru.itmo.clothesadvisor.adapter.http.wardrobe.WardrobeItemPhotoResponse
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.ADD_WARDROBE_PHOTOS
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyService
import ru.itmo.clothesadvisor.adapter.account.CurrentUserService
import tools.jackson.core.type.TypeReference

@Service
internal class WardrobeItemPhotoService(
    private val metadata: PhotoMetadata,
    files: PhotoContents,
    private val users: CurrentUserService,
    private val idempotency: IdempotencyService,
) {
    private val itemPhotos = ItemPhotos(metadata, files)
    private val responseType = object : TypeReference<List<WardrobeItemPhotoResponse>>() {}

    fun add(
        ownerId: Long,
        itemId: Long,
        files: List<ByteArray>,
        key: String? = null,
    ): List<WardrobeItemPhotoResponse> {
        users.requireActive(ownerId)
        if (key != null) metadata.requireOwnedItem(ownerId, itemId)

        return idempotency.execute(
            actorId = ownerId,
            operation = ADD_WARDROBE_PHOTOS,
            key = key,
            payload = listOf(ownerId, itemId),
            responseType = responseType,
            files = files,
        ) { completion ->
            val uploaded = runBlocking { itemPhotos.uploadForAddition(ownerId, itemId, files) }
            users.requireActive(ownerId)

            completion.commit {
                metadata.save(ownerId, itemId, uploaded).map { it.response() }
            }
        }
    }

    fun list(ownerId: Long, itemId: Long): List<WardrobeItemPhotoResponse> =
        metadata.list(ownerId, itemId).map { it.response() }

    fun getOwnContent(ownerId: Long, itemId: Long, photoId: Long): WardrobeItemPhotoContent = runBlocking {
        guardedDownload(authorize = { users.requireActive(ownerId) }) {
            getContentAsync(ownerId, itemId, photoId)
        }
    }

    fun getContent(ownerId: Long, itemId: Long, photoId: Long): WardrobeItemPhotoContent =
        runBlocking { getContentAsync(ownerId, itemId, photoId) }

    suspend fun getContentAsync(ownerId: Long, itemId: Long, photoId: Long): WardrobeItemPhotoContent =
        itemPhotos.download(ownerId, itemId, photoId).let { WardrobeItemPhotoContent(it.contentType, it.bytes) }

    fun delete(ownerId: Long, itemId: Long, photoId: Long) {
        metadata.delete(ownerId, itemId, photoId)
    }

    private fun ItemPhoto.response() =
        WardrobeItemPhotoResponse(id, itemId, file.contentType, file.sizeBytes, createdAt)
}
