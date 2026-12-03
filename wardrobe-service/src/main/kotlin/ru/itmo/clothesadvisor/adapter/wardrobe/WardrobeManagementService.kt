package ru.itmo.clothesadvisor.adapter.wardrobe

import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.adapter.http.wardrobe.CreateWardrobeItemRequest
import ru.itmo.clothesadvisor.adapter.http.wardrobe.WardrobeItemResponse
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.CREATE_WARDROBE_ITEM
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyService
import ru.itmo.clothesadvisor.adapter.account.CurrentUserService
import tools.jackson.core.type.TypeReference
import kotlinx.coroutines.runBlocking
import ru.itmo.clothesadvisor.application.port.wardrobe.PhotoContents
import ru.itmo.clothesadvisor.application.port.wardrobe.PhotoMetadata

@Service
internal class WardrobeManagementService(
    private val items: WardrobeItemService,
    private val photos: PhotoMetadata,
    private val photoFiles: PhotoContents,
    private val categories: WardrobeCategoryService,
    private val users: CurrentUserService,
    private val idempotency: IdempotencyService,
    transactionManager: PlatformTransactionManager,
) {
    private val transaction = TransactionTemplate(transactionManager)

    fun create(
        ownerId: Long,
        request: CreateWardrobeItemRequest,
        key: String? = null,
    ): WardrobeItemResponse {
        users.requireActive(ownerId)
        return idempotency.execute(
            ownerId, CREATE_WARDROBE_ITEM, key, listOf(ownerId, request),
            object : TypeReference<WardrobeItemResponse>() {},
        ) { completion ->
            completion.commit { items.create(ownerId, request) }
        }
    }

    fun createWithPhotos(
        ownerId: Long,
        request: CreateWardrobeItemRequest,
        files: List<ByteArray>,
        key: String? = null,
    ): WardrobeItemResponse {
        users.requireActive(ownerId)
        return idempotency.execute(
            ownerId, CREATE_WARDROBE_ITEM, key, listOf(ownerId, request),
            object : TypeReference<WardrobeItemResponse>() {}, files,
        ) { completion ->
            val inspected = photoFiles.inspect(files, allowEmpty = true)
            categories.getById(request.categoryId)
            val uploaded = runBlocking { photoFiles.upload(inspected) }
            users.requireActive(ownerId)
            completion.commit {
                transaction.execute {
                    val created = items.create(ownerId, request)
                    photos.save(ownerId, created.id, uploaded)
                    created
                }
            }
        }
    }
}
