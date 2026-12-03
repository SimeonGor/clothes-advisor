package ru.itmo.clothesadvisor.application.port.wardrobe

import ru.itmo.clothesadvisor.application.wardrobe.ItemPhoto
import ru.itmo.clothesadvisor.application.wardrobe.StoredPhoto

internal interface PhotoMetadata {
    fun requireOwnedItem(ownerId: Long, itemId: Long)
    fun snapshot(ownerId: Long, itemId: Long, photoId: Long): ItemPhoto
    fun countOwned(ownerId: Long, itemId: Long): Long
    fun list(ownerId: Long, itemId: Long): List<ItemPhoto>
    fun save(ownerId: Long, itemId: Long, uploaded: List<StoredPhoto>): List<ItemPhoto>
    fun delete(ownerId: Long, itemId: Long, photoId: Long)
}
