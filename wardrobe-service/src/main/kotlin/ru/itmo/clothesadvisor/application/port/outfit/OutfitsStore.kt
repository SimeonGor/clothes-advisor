package ru.itmo.clothesadvisor.application.port.outfit

import ru.itmo.clothesadvisor.application.outfit.OutfitDraft
import ru.itmo.clothesadvisor.application.outfit.OutfitRecord
import ru.itmo.clothesadvisor.application.outfit.Weather

internal interface OutfitsStore {
    fun sourceExists(ownerId: Long, sourceId: Long): Boolean
    fun precipitationExists(id: Long): Boolean
    fun ownedItemsCount(ownerId: Long, ids: List<Long>): Long
    fun create(ownerId: Long, authorId: Long, source: String, draft: OutfitDraft): OutfitRecord
    fun saveWeather(id: Long, weather: Weather)
    fun saveItems(id: Long, ids: List<Long>)
    fun lock(ownerId: Long, id: Long): OutfitRecord?
    fun archiveRatings(id: Long)
    fun delete(outfit: OutfitRecord)
    fun publishCreated(id: Long, ownerId: Long)
}
