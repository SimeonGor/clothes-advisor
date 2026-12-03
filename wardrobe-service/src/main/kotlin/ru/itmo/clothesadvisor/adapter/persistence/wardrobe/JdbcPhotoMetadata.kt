package ru.itmo.clothesadvisor.adapter.persistence.wardrobe

import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.application.wardrobe.ItemPhoto
import ru.itmo.clothesadvisor.application.wardrobe.PhotoLimits
import ru.itmo.clothesadvisor.application.port.wardrobe.PhotoMetadata
import ru.itmo.clothesadvisor.application.wardrobe.StoredPhoto
import ru.itmo.clothesadvisor.domain.EntityNotFoundException

@Component
internal class JdbcPhotoMetadata(
    private val items: WardrobeItemRepository,
    private val photos: WardrobeItemPhotoRepository,
    transactionManager: PlatformTransactionManager,
) : PhotoMetadata {
    private val transaction = TransactionTemplate(transactionManager)

    override fun requireOwnedItem(ownerId: Long, itemId: Long) {
        items.findByIdAndOwnerId(itemId, ownerId) ?: throw EntityNotFoundException()
    }

    override fun countOwned(ownerId: Long, itemId: Long): Long = transaction.execute {
        requireOwnedItem(ownerId, itemId)
        photos.countByItemId(itemId)
    }

    override fun snapshot(ownerId: Long, itemId: Long, photoId: Long): ItemPhoto = transaction.execute {
        findOwnedPhoto(ownerId, itemId, photoId).snapshot(photoId)
    }

    override fun list(ownerId: Long, itemId: Long): List<ItemPhoto> = transaction.execute {
        requireOwnedItem(ownerId, itemId)
        photos.findAllByItemIdOrderByIdAsc(itemId).map { it.snapshot() }
    }

    override fun save(ownerId: Long, itemId: Long, uploaded: List<StoredPhoto>): List<ItemPhoto> = transaction.execute {
        items.lockOwned(itemId, ownerId) ?: throw EntityNotFoundException()
        PhotoLimits.requireCapacity(photos.countByItemId(itemId), uploaded.size)
        uploaded.map { photos.create(itemId, it.fileId, it.contentType, it.sizeBytes).snapshot() }
    }

    override fun delete(ownerId: Long, itemId: Long, photoId: Long) {
        transaction.executeWithoutResult {
            items.lockOwned(itemId, ownerId) ?: throw EntityNotFoundException()
            photos.delete(findOwnedPhoto(ownerId, itemId, photoId))
        }
    }

    private fun findOwnedPhoto(ownerId: Long, itemId: Long, photoId: Long): WardrobeItemPhoto =
        photos.findByIdAndItemIdAndItemOwnerId(photoId, itemId, ownerId) ?: throw EntityNotFoundException()

    private fun WardrobeItemPhoto.snapshot(photoId: Long = requireNotNull(id)) =
        ItemPhoto(photoId, itemId, StoredPhoto(fileId, contentType, sizeBytes), createdAt)
}
