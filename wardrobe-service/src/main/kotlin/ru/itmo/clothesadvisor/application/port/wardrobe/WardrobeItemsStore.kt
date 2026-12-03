package ru.itmo.clothesadvisor.application.port.wardrobe

import ru.itmo.clothesadvisor.application.wardrobe.ItemCategory
import ru.itmo.clothesadvisor.application.wardrobe.ItemDetails
import ru.itmo.clothesadvisor.application.wardrobe.ItemSnapshot

internal interface WardrobeItemsStore {
    fun requireCategory(id: Long): ItemCategory
    fun create(ownerId: Long, details: ItemDetails, category: ItemCategory): ItemSnapshot
    fun find(ownerId: Long, id: Long): ItemSnapshot?
    fun list(ownerId: Long, limit: Int, offset: Long): List<ItemSnapshot>
    fun update(previous: ItemSnapshot, details: ItemDetails, category: ItemCategory): ItemSnapshot
    fun delete(previous: ItemSnapshot)
    fun archive(previous: ItemSnapshot)
}
