package ru.itmo.clothesadvisor.application.wardrobe

import ru.itmo.clothesadvisor.application.port.wardrobe.WardrobeItemsStore

import java.time.Instant
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.wardrobe.WardrobeItemAvailability

internal data class ItemDetails(
    val name: String, val categoryId: Long, val color: String, val material: String,
    val availability: WardrobeItemAvailability = WardrobeItemAvailability.AVAILABLE,
)

internal data class ItemSnapshot(
    val id: Long, val ownerId: Long, val details: ItemDetails, val version: Long,
    val createdAt: Instant, val modifiedAt: Instant, val category: ItemCategory,
)
internal data class ItemCategory(val id: Long, val code: String, val name: String)

internal class VersionConflict(message: String) : RuntimeException(message)

/** Each mutation is invoked inside a single synchronous store transaction. */
internal class WardrobeItems(private val store: WardrobeItemsStore) {
    fun create(ownerId: Long, details: ItemDetails): ItemSnapshot {
        val category = store.requireCategory(details.categoryId)
        return store.create(ownerId, details, category)
    }

    fun list(ownerId: Long, limit: Int, offset: Long) = store.list(ownerId, limit, offset)

    fun get(ownerId: Long, id: Long): ItemSnapshot = store.find(ownerId, id) ?: throw EntityNotFoundException()

    fun update(ownerId: Long, id: Long, version: Long, details: ItemDetails, availabilitySpecified: Boolean): ItemSnapshot {
        val previous = get(ownerId, id)
        checkVersion(previous, version)
        val category = store.requireCategory(details.categoryId)
        val changed = if (availabilitySpecified) details else details.copy(availability = previous.details.availability)
        if (previous.details == changed) return previous
        val saved = store.update(previous, changed, category)
        store.archive(previous)
        return saved
    }

    fun delete(ownerId: Long, id: Long, version: Long) {
        val previous = get(ownerId, id)
        checkVersion(previous, version)
        store.delete(previous)
        store.archive(previous)
    }

    private fun checkVersion(item: ItemSnapshot, expected: Long) {
        if (item.version != expected) throw VersionConflict("Wardrobe item ${item.id} version conflict")
    }
}
