package ru.itmo.clothesadvisor.domain.stylistrequest

import java.math.BigDecimal

internal data class StylistRequestWeather(
    val temperatureC: BigDecimal,
    val precipitationTypeId: Long,
    val windSpeedMps: BigDecimal,
)
