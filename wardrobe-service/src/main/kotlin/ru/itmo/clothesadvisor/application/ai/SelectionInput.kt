package ru.itmo.clothesadvisor.application.ai

import java.math.BigDecimal
import java.util.UUID

internal data class AiJobInput(val name: String, val sourceOutfitId: Long?, val precipitationTypeId: Long, val selection: SelectionInput)
internal data class SelectionInput(
    val weather: SelectionWeather, val occasion: String?, val preferredStyle: String?,
    val stylePreferences: SelectionStylePreferences?, val requiredItemIds: List<Long>, val candidates: List<SelectionCandidate>,
)
internal data class SelectionCandidate(
    val itemId: Long, val name: String, val categoryCode: String, val categoryName: String,
    val color: String, val material: String, val photoId: Long, val fileId: UUID,
    val contentType: String, val sizeBytes: Long,
)
data class SelectionStylePreferences(val preferredColorsAndMaterials: String, val avoidances: String, val additionalWishes: String)
data class SelectionWeather(val temperatureC: BigDecimal, val windSpeedMps: BigDecimal, val precipitationCode: String, val precipitationName: String)
