package ru.itmo.clothesadvisor.adapter.wardrobe

import jakarta.validation.ConstraintViolationException
import jakarta.validation.Validator
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.itmo.clothesadvisor.application.port.wardrobe.*
import ru.itmo.clothesadvisor.application.wardrobe.*
import ru.itmo.clothesadvisor.adapter.http.wardrobe.CreateWardrobeItemRequest
import ru.itmo.clothesadvisor.adapter.http.wardrobe.UpdateWardrobeItemRequest
import ru.itmo.clothesadvisor.adapter.http.wardrobe.WardrobeItemResponse
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItem
import ru.itmo.clothesadvisor.domain.wardrobe.WardrobeItemAvailability
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemHistory
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeCategory
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemHistoryRepository
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemRepository

/** JDBC/validation adapter. Business mutations live in [WardrobeItems]. */
@Service
@Transactional(readOnly = true)
internal class WardrobeItemService(
    private val items: WardrobeItemRepository,
    private val history: WardrobeItemHistoryRepository,
    private val categories: WardrobeCategoryService,
    private val validator: Validator,
) {
    private val useCase = WardrobeItems(object : WardrobeItemsStore {
        override fun requireCategory(id: Long) = categories.getById(id).let { ItemCategory(requireNotNull(it.id), it.code, it.name) }
        override fun create(ownerId: Long, details: ItemDetails, category: ItemCategory) = items.create(
            ownerId, category.row(), details.name, details.color, details.material,
        ).snapshot()
        override fun find(ownerId: Long, id: Long) = items.findByIdAndOwnerId(id, ownerId)?.snapshot()
        override fun list(ownerId: Long, limit: Int, offset: Long) = items.findPage(ownerId, limit, offset).map { it.snapshot() }
        override fun update(previous: ItemSnapshot, details: ItemDetails, category: ItemCategory): ItemSnapshot {
            val row = previous.row()
            row.replace(category.row(), details.name, details.color, details.material, details.availability)
            return items.update(row).snapshot()
        }
        override fun delete(previous: ItemSnapshot) = items.delete(previous.row())
        override fun archive(previous: ItemSnapshot) { history.insert(WardrobeItemHistory(previous.row())) }
    })

    @Transactional
    fun create(ownerId: Long, request: CreateWardrobeItemRequest): WardrobeItemResponse {
        validate(request)
        return useCase.create(ownerId, ItemDetails(request.name, request.categoryId, request.color, request.material)).response()
    }

    fun list(ownerId: Long, pageable: Pageable) = useCase.list(ownerId, pageable.pageSize, pageable.offset).map { it.response() }
    fun get(ownerId: Long, id: Long) = useCase.get(ownerId, id).response()

    @Transactional
    fun update(ownerId: Long, id: Long, request: UpdateWardrobeItemRequest): WardrobeItemResponse {
        validate(request)
        return versioned {
            useCase.update(ownerId, id, request.version,
                ItemDetails(request.name, request.categoryId, request.color, request.material,
                    request.availability ?: WardrobeItemAvailability.AVAILABLE), request.availability != null).response()
        }
    }

    @Transactional
    fun delete(ownerId: Long, id: Long, expectedVersion: Long) = versioned { useCase.delete(ownerId, id, expectedVersion) }

    private fun validate(request: Any) {
        val violations = validator.validate(request)
        if (violations.isNotEmpty()) throw ConstraintViolationException(violations)
    }

    private fun ItemCategory.row() = WardrobeCategory(code, name).also { it.id = id }
    private fun ItemSnapshot.row() = WardrobeItem(ownerId, category.row(), details.name,
        details.color, details.material, createdAt, modifiedAt, details.availability).also {
        it.id = id
        it.version = version
    }
    private fun WardrobeItem.snapshot() = ItemSnapshot(requireNotNull(id), ownerId,
        ItemDetails(name, requireNotNull(category.id), color, material, availability), version, createdAt, modifiedAt,
        ItemCategory(requireNotNull(category.id), category.code, category.name))
    private fun ItemSnapshot.response() = WardrobeItemResponse(id, details.name, details.categoryId, details.color,
        details.material, version, createdAt, modifiedAt, details.availability)
}

internal inline fun <T> versioned(action: () -> T): T = try { action() } catch (failure: VersionConflict) {
    throw OptimisticLockingFailureException(failure.message ?: "Version conflict", failure)
}
