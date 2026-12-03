package ru.itmo.clothesadvisor.adapter.ai

import ru.itmo.clothesadvisor.application.ai.SelectionPlan
import ru.itmo.clothesadvisor.application.ai.CandidateCriteria
import ru.itmo.clothesadvisor.application.outfit.Weather

import ru.itmo.clothesadvisor.adapter.http.ai.CreateAiCapsuleRequest
import ru.itmo.clothesadvisor.adapter.http.ai.CreateAiOutfitReplacementRequest
import ru.itmo.clothesadvisor.adapter.http.ai.CreateAiOutfitRequest
import ru.itmo.clothesadvisor.adapter.http.outfit.OutfitResponse
import ru.itmo.clothesadvisor.adapter.http.outfit.OutfitWeatherDto

internal fun CreateAiOutfitRequest.plan() = SelectionPlan(
    CandidateCriteria(weather.toWeather(), candidateItemIds, null, emptySet()), occasion, preferredStyle,
)

internal fun CreateAiCapsuleRequest.plan() = SelectionPlan(
    CandidateCriteria(weather.toWeather(), candidateItemIds, null, emptySet()), occasion, preferredStyle,
)

internal fun CreateAiOutfitReplacementRequest.plan(source: OutfitResponse): SelectionPlan {
    val (required, replaced) = ru.itmo.clothesadvisor.application.ai.SelectionRules.replacement(source.itemIds, replaceItemIds)
    return SelectionPlan(
        CandidateCriteria(source.weather.toWeather(), candidateItemIds, required, replaced),
        source.occasion, source.preferredStyle,
    )
}

private fun OutfitWeatherDto.toWeather() = Weather(temperatureC, precipitationTypeId, windSpeedMps)

internal fun Weather.toDto() = OutfitWeatherDto(temperatureC, precipitationTypeId, windSpeedMps)
