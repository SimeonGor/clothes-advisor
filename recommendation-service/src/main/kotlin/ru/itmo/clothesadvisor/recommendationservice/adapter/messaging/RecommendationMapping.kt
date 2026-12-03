package ru.itmo.clothesadvisor.recommendationservice.adapter.messaging

import ru.itmo.clothesadvisor.recommendationservice.application.*
import ru.itmo.clothesadvisor.recommendationservice.application.port.*
import ru.itmo.clothesadvisor.recommendationservice.domain.*
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.domain
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.wire

internal fun RecommendationRequested.domain() = RecommendationCommand(requestMonth, requestId, ownerId, inputVersion,
    goal, acceptedAt, startDeadline, input.domain())
internal fun RecommendationInput.domain(): RecommendationSnapshot {
    val supplied: List<RecommendationCandidate?> = candidates
    val mapped = supplied.map { it?.domain() }
    return RecommendationSnapshot(weather.domain(), mapped, occasion, preferredStyle, requiredItemIds, stylePreferences?.domain())
}
internal fun RecommendationCandidate.domain() = CandidateSnapshot(itemId, name, categoryCode, categoryName, color, material,
    photoId, fileId, contentType, sizeBytes)
internal fun RecommendationSnapshot.wire() = RecommendationInput(weather.wire(), candidates.map { requireNotNull(it).wire() },
    occasion, preferredStyle, requiredItemIds, stylePreferences?.wire())
internal fun CandidateSnapshot.wire() = RecommendationCandidate(itemId, name, categoryCode, categoryName, color, material,
    photoId, fileId, contentType, sizeBytes)
internal fun AdmissionDecision.wire() = RequestAcceptance.valueOf(name)
