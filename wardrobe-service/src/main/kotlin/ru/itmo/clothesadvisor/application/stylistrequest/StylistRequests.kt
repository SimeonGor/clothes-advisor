package ru.itmo.clothesadvisor.application.stylistrequest

import ru.itmo.clothesadvisor.application.port.stylistrequest.StylistRequestsStore

import java.time.Instant
import ru.itmo.clothesadvisor.application.wardrobe.VersionConflict
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.stylistrequest.StylistRequestStatus
import ru.itmo.clothesadvisor.domain.stylistrequest.StylistRequestWeather

internal class UnknownPrecipitation : RuntimeException()
internal data class RequestSnapshot(
    val id: Long, val ownerId: Long, val stylistId: Long, val wishes: String,
    val status: StylistRequestStatus, val version: Long, val createdAt: Instant,
    val modifiedAt: Instant, val weather: StylistRequestWeather,
)
internal class StylistRequests(private val store: StylistRequestsStore) {
    fun create(ownerId: Long, stylistId: Long, wishes: String?, weather: StylistRequestWeather): RequestSnapshot {
        if (!store.precipitationExists(weather.precipitationTypeId)) throw UnknownPrecipitation()
        val id = store.create(ownerId, stylistId, wishes.orEmpty())
        store.saveWeather(id, weather)
        store.publish("StylistRequestCreated", id, ownerId, stylistId)
        return get(id, ownerId)
    }
    fun get(id: Long, ownerId: Long, stylistId: Long? = null) = store.find(id, ownerId, stylistId) ?: throw EntityNotFoundException()
    fun cancel(ownerId: Long, id: Long, version: Long): RequestSnapshot {
        val previous = store.lock(id, ownerId) ?: throw EntityNotFoundException()
        if (previous.version != version) throw conflict(id)
        if (previous.status == StylistRequestStatus.CANCELLED) return previous
        if (previous.status != StylistRequestStatus.PENDING) throw conflict(id)
        if (!store.archive(id, ownerId, version)) throw conflict(id)
        if (!store.cancel(id, ownerId, version)) throw conflict(id)
        store.publish("StylistRequestCancelled", id, ownerId, previous.stylistId)
        return get(id, ownerId)
    }
    fun answer(stylistId: Long, ownerId: Long, id: Long, version: Long, name: String,
               items: List<Long?>, explanation: String): RequestSnapshot {
        val previous = store.lock(id, ownerId)?.takeIf { it.stylistId == stylistId } ?: throw EntityNotFoundException()
        if (previous.version != version || previous.status != StylistRequestStatus.PENDING) throw conflict(id)
        if (!store.archive(id, ownerId, version)) throw conflict(id)
        val outfitId = store.createOutfit(stylistId, ownerId, name, items, previous.weather, explanation)
        store.saveAnswer(id, outfitId)
        if (!store.answer(id, ownerId, stylistId, version)) throw conflict(id)
        store.publish("StylistRequestAnswered", id, ownerId, stylistId)
        return get(id, ownerId, stylistId)
    }
    private fun conflict(id: Long) = VersionConflict("Stylist request $id version or state conflict")
}
