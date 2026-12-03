package ru.itmo.clothesadvisor.adapter.http.wardrobe

import org.springframework.web.bind.annotation.RestController
import ru.itmo.clothesadvisor.adapter.http.toPageRequest
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser

@RestController
internal class AdminWardrobeController(private val wardrobe: ReactiveAdminWardrobeService) : AdminWardrobeApi {
    override fun listItems(
        user: CurrentUser,
        ownerId: Long,
        page: Int,
        size: Int,
    ) =
        wardrobe.listItems(user.id, ownerId, toPageRequest(page, size))

    override fun getItem(
        user: CurrentUser,
        ownerId: Long,
        itemId: Long,
    ) =
        wardrobe.getItem(user.id, ownerId, itemId)

    override fun listPhotos(
        user: CurrentUser,
        ownerId: Long,
        itemId: Long,
    ) =
        wardrobe.listPhotos(user.id, ownerId, itemId)

    override fun getPhotoContent(
        user: CurrentUser,
        ownerId: Long,
        itemId: Long,
        photoId: Long,
    ) =
        wardrobe.getPhotoContent(user.id, ownerId, itemId, photoId)
            .map { it.toPhotoContentResponse() }

    override fun deletePhoto(
        user: CurrentUser,
        ownerId: Long,
        itemId: Long,
        photoId: Long,
    ) =
        wardrobe.deletePhoto(user.id, ownerId, itemId, photoId)
}
