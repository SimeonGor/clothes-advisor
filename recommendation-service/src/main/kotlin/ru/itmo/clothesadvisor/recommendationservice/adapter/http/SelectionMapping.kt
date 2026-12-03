package ru.itmo.clothesadvisor.recommendationservice.adapter.http

import ru.itmo.clothesadvisor.recommendationservice.application.*
import ru.itmo.clothesadvisor.recommendationservice.application.port.*
import ru.itmo.clothesadvisor.recommendationservice.domain.*

internal fun ItemSelectionWeather.domain() = Weather(temperatureC, windSpeedMps, precipitationCode, precipitationName)
internal fun Weather.wire() = ItemSelectionWeather(temperatureC, windSpeedMps, precipitationCode, precipitationName)
internal fun ItemSelectionStylePreferences.domain() = StylePreferences(preferredColorsAndMaterials, avoidances, additionalWishes)
internal fun StylePreferences.wire() = ItemSelectionStylePreferences(preferredColorsAndMaterials, avoidances, additionalWishes)
internal fun ItemSelectionRequest.domain(): Selection {
    val supplied: List<ItemSelectionCandidate?> = candidates
    return Selection(weather.domain(), supplied.map { it?.let {
        SelectionCandidate(it.itemId, it.name, it.categoryCode, it.categoryName, it.color, it.material, it.contentType, it.imageBase64)
    } }, occasion, preferredStyle, requiredItemIds, stylePreferences?.domain())
}
internal fun Selection.wire() = ItemSelectionRequest(weather.wire(), candidates.map { candidate ->
    val it = requireNotNull(candidate)
    ItemSelectionCandidate(it.itemId, it.name, it.categoryCode, it.categoryName, it.color, it.material,
        it.contentType, it.photo)
}, occasion, preferredStyle, requiredItemIds, stylePreferences?.wire())
internal fun ItemSelectionResponse.domain() = SelectedItems(itemIds, explanation)
internal fun SelectedItems.wire() = ItemSelectionResponse(itemIds, explanation)
