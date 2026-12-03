package ru.itmo.clothesadvisor.recommendationservice.adapter.messaging

import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.ItemSelectionStylePreferences
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.ItemSelectionWeather
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal

data class RecommendationRequested(
    val requestMonth: LocalDate,
    val requestId: UUID,
    val ownerId: Long,
    val inputVersion: Int,
    val goal: SelectionGoal,
    val acceptedAt: Instant,
    val startDeadline: Instant,
    val input: RecommendationInput,
) {
    internal fun validForAdmission(): Boolean = domain().validForAdmission()
}

data class RecommendationCandidate(
    val itemId: Long,
    val name: String,
    val categoryCode: String,
    val categoryName: String,
    val color: String,
    val material: String,
    val photoId: Long,
    val fileId: UUID,
    val contentType: String,
    val sizeBytes: Long,
)

data class RecommendationInput(
    val weather: ItemSelectionWeather,
    val candidates: List<RecommendationCandidate>,
    val occasion: String? = null,
    val preferredStyle: String? = null,
    val requiredItemIds: List<Long>? = null,
    val stylePreferences: ItemSelectionStylePreferences? = null,
) {
    internal fun validForAdmission(): Boolean = domain().validForAdmission()

    internal fun comparableV1() = domain().comparableV1().wire()
}

enum class RequestAcceptance {
    ACCEPTED, DUPLICATE, INPUT_CONFLICT, INVALID_INPUT, UNSUPPORTED_INPUT_VERSION,
    REQUEST_PERIOD_CLOSED, FUTURE_REQUEST_PERIOD,
}
