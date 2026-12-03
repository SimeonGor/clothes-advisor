package ru.itmo.clothesadvisor.application.port.capsule

import ru.itmo.clothesadvisor.application.capsule.CapsuleRecord

import ru.itmo.clothesadvisor.application.outfit.Weather

internal interface CapsulesStore {
    fun ownedItemsCount(ownerId: Long, ids: List<Long>): Long
    fun create(ownerId: Long, name: String): CapsuleRecord
    fun createAi(ownerId: Long, name: String, occasion: String?, preferredStyle: String?, explanation: String): CapsuleRecord
    fun saveItems(id: Long, ids: List<Long>)
    fun saveWeather(id: Long, weather: Weather)
    fun lock(ownerId: Long, id: Long): CapsuleRecord?
    fun delete(capsule: CapsuleRecord)
}
