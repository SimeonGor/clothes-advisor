package ru.itmo.clothesadvisor.recommendationservice.domain

import java.math.BigDecimal
import java.io.InputStream

/** An operation-owned photo. Storage and encoding belong to the adapter.
 * Each call opens a fresh canonical ASCII base64 stream; the caller owns and closes that reader.
 * Closing a reader does not release the photo's operation scope.
 */
fun interface SelectionPhoto {
    fun open(): InputStream
}

data class Weather(val temperatureC: BigDecimal, val windSpeedMps: BigDecimal,
    val precipitationCode: String, val precipitationName: String)
data class StylePreferences(val preferredColorsAndMaterials: String, val avoidances: String, val additionalWishes: String)
data class SelectionCandidate(val itemId: Long, val name: String, val categoryCode: String,
    val categoryName: String, val color: String, val material: String, val contentType: String, val photo: SelectionPhoto)
data class Selection(val weather: Weather, val candidates: List<SelectionCandidate?>,
    val occasion: String? = null, val preferredStyle: String? = null, val requiredItemIds: List<Long?>? = null,
    val stylePreferences: StylePreferences? = null)
data class SelectedItems(val itemIds: List<Long>, val explanation: String)

/** JSON shape and numeric decoding are checked by the provider adapter before this policy. */
fun validateSelectedItems(selected: SelectedItems, allowed: Set<Long>, required: List<Long?>?): SelectedItems {
    fun invalid(): Nothing = throw AiSelectionException(AiSelectionFailure.INVALID_RESPONSE)
    if (selected.explanation.isBlank() || selected.explanation.length > 2000 ||
        selected.itemIds.any { it !in allowed } || selected.itemIds.distinct().size != selected.itemIds.size) invalid()
    if (selected.itemIds.isEmpty()) throw AiSelectionException(AiSelectionFailure.NO_SELECTION)
    if (required != null && (!selected.itemIds.containsAll(required) || selected.itemIds.none { it !in required })) invalid()
    return selected
}
