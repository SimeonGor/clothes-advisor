package ru.itmo.clothesadvisor.adapter.recommendation

import com.fasterxml.jackson.annotation.JsonInclude

data class ItemSelectionRequest(
    val weather: ItemSelectionWeather,
    val candidates: List<ItemSelectionCandidate>,
    val occasion: String? = null,
    val preferredStyle: String? = null,
    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    val requiredItemIds: List<Long?>? = null,
    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    val stylePreferences: ItemSelectionStylePreferences? = null,
)

typealias ItemSelectionStylePreferences = ru.itmo.clothesadvisor.application.ai.SelectionStylePreferences
typealias ItemSelectionWeather = ru.itmo.clothesadvisor.application.ai.SelectionWeather

data class ItemSelectionCandidate(
    val itemId: Long,
    val name: String,
    val categoryCode: String,
    val categoryName: String,
    val color: String,
    val material: String,
    val contentType: String,
    @get:tools.jackson.databind.annotation.JsonSerialize(using = SelectionImageSerializer::class)
    val imageBase64: SelectionImage,
)

// The outfit consumer still accepts legacy responses; capsule consumers must require explanation.
data class ItemSelectionResponse(val itemIds: List<Long>, val explanation: String? = null)
