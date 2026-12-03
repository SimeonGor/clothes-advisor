package ru.itmo.clothesadvisor.application.capsule

import ru.itmo.clothesadvisor.application.port.capsule.CapsulesStore

import java.time.Instant
import ru.itmo.clothesadvisor.application.outfit.Weather
import ru.itmo.clothesadvisor.domain.EntityNotFoundException

internal class InvalidCapsule : RuntimeException()
internal data class CapsuleRecord(
    val id: Long, val ownerId: Long, val name: String, val createdAt: Instant, val source: String,
    val occasion: String?, val preferredStyle: String?, val explanation: String?,
)
internal class Capsules(private val store: CapsulesStore) {
    fun validateIds(ids: List<Long?>): List<Long> {
        if (ids.size !in 1..20 || ids.any { it == null || it <= 0 } || ids.distinct().size != ids.size) throw InvalidCapsule()
        return ids.map { requireNotNull(it) }
    }
    fun create(ownerId: Long, name: String, ids: List<Long>): CapsuleRecord {
        if (store.ownedItemsCount(ownerId, ids) != ids.size.toLong()) throw EntityNotFoundException()
        val capsule = store.create(ownerId, name)
        store.saveItems(capsule.id, ids)
        return capsule
    }
    fun createAi(ownerId: Long, name: String, ids: List<Long>, weather: Weather,
                 occasion: String?, preferredStyle: String?, explanation: String): CapsuleRecord {
        val capsule = store.createAi(ownerId, name, occasion, preferredStyle, explanation)
        store.saveWeather(capsule.id, weather)
        store.saveItems(capsule.id, ids)
        return capsule
    }
    fun delete(ownerId: Long, id: Long) {
        store.delete(store.lock(ownerId, id) ?: throw EntityNotFoundException())
    }
}
