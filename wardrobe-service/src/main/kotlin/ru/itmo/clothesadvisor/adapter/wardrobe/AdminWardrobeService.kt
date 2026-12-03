package ru.itmo.clothesadvisor.adapter.wardrobe

import kotlinx.coroutines.runBlocking
import ru.itmo.clothesadvisor.application.wardrobe.guardedDownload
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.adapter.account.BlockingAccountClient
import ru.itmo.clothesadvisor.adapter.http.wardrobe.WardrobeItemPhotoContent
import ru.itmo.clothesadvisor.adapter.http.wardrobe.WardrobeItemPhotoResponse
import ru.itmo.clothesadvisor.adapter.http.wardrobe.WardrobeItemResponse

@Service
internal class AdminWardrobeService(
    private val accounts: BlockingAccountClient,
    private val items: WardrobeItemService,
    private val photos: WardrobeItemPhotoService,
) {
    fun listItems(adminId: Long, ownerId: Long, pageable: Pageable): List<WardrobeItemResponse> {
        accounts.requireAdminAccess(adminId, ownerId)
        return items.list(ownerId, pageable)
    }

    fun getItem(adminId: Long, ownerId: Long, itemId: Long): WardrobeItemResponse {
        accounts.requireAdminAccess(adminId, ownerId)
        return items.get(ownerId, itemId)
    }

    fun listPhotos(adminId: Long, ownerId: Long, itemId: Long): List<WardrobeItemPhotoResponse> {
        accounts.requireAdminAccess(adminId, ownerId)
        return photos.list(ownerId, itemId)
    }

    fun getPhotoContent(
        adminId: Long,
        ownerId: Long,
        itemId: Long,
        photoId: Long,
    ): WardrobeItemPhotoContent {
        return runBlocking {
            guardedDownload(authorize = { accounts.requireAdminAccess(adminId, ownerId) }) {
                photos.getContentAsync(ownerId, itemId, photoId)
            }
        }
    }

    fun deletePhoto(adminId: Long, ownerId: Long, itemId: Long, photoId: Long) {
        accounts.requireAdminAccess(adminId, ownerId)
        photos.delete(ownerId, itemId, photoId)
    }
}
