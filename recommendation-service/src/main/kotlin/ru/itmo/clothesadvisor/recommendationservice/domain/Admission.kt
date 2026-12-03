package ru.itmo.clothesadvisor.recommendationservice.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

// R2DBC encodes earlier values as -infinity. PostgreSQL excludes the upper endpoint.
private val firstFiniteTimestamp = Instant.parse("-4712-01-01T00:00:00Z")
private val endOfFiniteTimestamps = Instant.parse("+294277-01-01T00:00:00Z")

data class RecommendationCommand(
    val requestMonth: LocalDate,
    val requestId: UUID,
    val ownerId: Long,
    val inputVersion: Int,
    val goal: SelectionGoal,
    val acceptedAt: Instant,
    val startDeadline: Instant,
    val input: RecommendationSnapshot,
) {
    internal fun validForAdmission(): Boolean =
        ownerId > 0 && acceptedAt >= firstFiniteTimestamp && startDeadline < endOfFiniteTimestamps &&
            startDeadline > acceptedAt && requestMonth == LocalDate.ofInstant(acceptedAt, ZoneOffset.UTC).withDayOfMonth(1) &&
            startDeadline.nano % 1000 == 0 && acceptedAt.nano % 1000 == 0 &&
            (goal != SelectionGoal.CAPSULE || input.requiredItemIds.isNullOrEmpty()) && input.validForAdmission()
}

data class CandidateSnapshot(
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

data class RecommendationSnapshot(
    val weather: Weather,
    val candidates: List<CandidateSnapshot?>,
    val occasion: String? = null,
    val preferredStyle: String? = null,
    val requiredItemIds: List<Long>? = null,
    val stylePreferences: StylePreferences? = null,
) {
    internal fun validForAdmission(): Boolean {
        if (weather.windSpeedMps.signum() < 0 || candidates.size !in 1..20 ||
            (occasion?.length ?: 0) > 300 || (preferredStyle?.length ?: 0) > 300
        ) return false
        if (stylePreferences != null && listOf(
                stylePreferences.preferredColorsAndMaterials, stylePreferences.avoidances,
                stylePreferences.additionalWishes,
            ).any { it.length > 2000 }
        ) return false

        if (candidates.any { it == null || it.itemId <= 0 || it.photoId <= 0 ||
                it.contentType !in setOf("image/jpeg", "image/png") || it.sizeBytes !in 1..10_000_000
            }
        ) return false
        val candidateIds = candidates.map { it!!.itemId }.toSet()
        val required: List<Long?> = requiredItemIds.orEmpty()
        return candidateIds.size == candidates.size && required.distinct().size == required.size &&
            required.all { it != null && it in candidateIds }
    }

    /** The V1 identity rules are applied only to comparison, never to the original stored snapshot. */
    internal fun comparableV1() = copy(
        candidates = candidates.sortedBy { it!!.itemId },
        requiredItemIds = requiredItemIds.orEmpty().sorted(),
        weather = weather.copy(
            temperatureC = weather.temperatureC.stripTrailingZeros(),
            windSpeedMps = weather.windSpeedMps.stripTrailingZeros(),
        ),
    )
}

enum class AdmissionDecision {
    ACCEPTED, DUPLICATE, INPUT_CONFLICT, INVALID_INPUT, UNSUPPORTED_INPUT_VERSION,
    REQUEST_PERIOD_CLOSED, FUTURE_REQUEST_PERIOD,
}

data class ExistingRecommendation(
    val ownerId: Long,
    val goal: SelectionGoal,
    val inputVersion: Int,
    val startDeadline: Instant,
    val input: RecommendationSnapshot,
) {
    fun matches(command: RecommendationCommand): Boolean =
        inputVersion == command.inputVersion && ownerId == command.ownerId && goal == command.goal &&
            startDeadline == command.startDeadline && input.comparableV1() == command.input.comparableV1()
}

internal data class RequestRetention(val closedBefore: LocalDate, val currentMonth: LocalDate, val validInput: Boolean) {
    fun decision(month: LocalDate): AdmissionDecision = when {
        !validInput -> AdmissionDecision.INVALID_INPUT
        month < closedBefore -> AdmissionDecision.REQUEST_PERIOD_CLOSED
        month > currentMonth -> AdmissionDecision.FUTURE_REQUEST_PERIOD
        else -> AdmissionDecision.ACCEPTED
    }
}
