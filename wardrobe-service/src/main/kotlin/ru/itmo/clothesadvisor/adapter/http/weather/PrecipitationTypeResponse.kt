package ru.itmo.clothesadvisor.adapter.http.weather

internal data class PrecipitationTypeResponse(
    val id: Long,
    val code: String,
    val name: String,
)
