package ru.itmo.clothesadvisor.application.outfit

import ru.itmo.clothesadvisor.application.port.outfit.OutfitsStore

import java.math.BigDecimal
import java.time.Instant
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionFailure

internal data class Weather(val temperatureC: BigDecimal, val precipitationTypeId: Long, val windSpeedMps: BigDecimal)
internal data class OutfitDraft(
    val name: String, val itemIds: List<Long?>, val weather: Weather,
    val occasion: String? = null, val preferredStyle: String? = null, val explanation: String? = null,
)
internal data class OutfitRecord(
    val id: Long, val ownerId: Long, val authorId: Long, val source: String, val name: String,
    val createdAt: Instant, val occasion: String?, val preferredStyle: String?, val explanation: String?,
)
internal data class CreatedOutfit(val outfit: OutfitRecord, val itemIds: List<Long>, val weather: Weather)
internal class InvalidOutfit : RuntimeException()
internal class Outfits(private val store: OutfitsStore) {
    fun requireSource(ownerId: Long, sourceId: Long?) {
        if (sourceId != null && !store.sourceExists(ownerId, sourceId)) throw AiSelectionException(AiSelectionFailure.SOURCE_CHANGED)
    }
    fun create(ownerId: Long, authorId: Long, source: String, draft: OutfitDraft, publishCreated: Boolean = false): CreatedOutfit {
        if (draft.itemIds.size !in 1..50 || draft.itemIds.any { it == null || it <= 0 } ||
            draft.itemIds.distinct().size != draft.itemIds.size) throw InvalidOutfit()
        val ids = draft.itemIds.map { requireNotNull(it) }
        if (!store.precipitationExists(draft.weather.precipitationTypeId)) throw InvalidOutfit()
        if (store.ownedItemsCount(ownerId, ids) != ids.size.toLong()) throw EntityNotFoundException()
        val outfit = store.create(ownerId, authorId, source, draft)
        store.saveWeather(outfit.id, draft.weather)
        store.saveItems(outfit.id, ids)
        if (publishCreated) store.publishCreated(outfit.id, ownerId)
        return CreatedOutfit(outfit, ids, draft.weather)
    }
    fun delete(ownerId: Long, id: Long) {
        val outfit = store.lock(ownerId, id) ?: throw EntityNotFoundException()
        store.archiveRatings(id)
        store.delete(outfit)
    }
}
