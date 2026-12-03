package ru.itmo.clothesadvisor.application.port.stylistrequest

import ru.itmo.clothesadvisor.application.stylistrequest.RequestSnapshot

import ru.itmo.clothesadvisor.domain.stylistrequest.StylistRequestWeather

internal interface StylistRequestsStore {
    fun precipitationExists(id: Long): Boolean
    fun create(ownerId: Long, stylistId: Long, wishes: String): Long
    fun saveWeather(id: Long, weather: StylistRequestWeather)
    fun find(id: Long, ownerId: Long, stylistId: Long? = null): RequestSnapshot?
    fun lock(id: Long, ownerId: Long): RequestSnapshot?
    fun archive(id: Long, ownerId: Long, version: Long): Boolean
    fun cancel(id: Long, ownerId: Long, version: Long): Boolean
    fun createOutfit(stylistId: Long, ownerId: Long, name: String, items: List<Long?>,
                     weather: StylistRequestWeather, explanation: String): Long
    fun saveAnswer(id: Long, outfitId: Long)
    fun answer(id: Long, ownerId: Long, stylistId: Long, version: Long): Boolean
    fun publish(type: String, id: Long, ownerId: Long, stylistId: Long)
}
