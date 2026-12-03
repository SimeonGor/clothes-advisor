package ru.itmo.clothesadvisor.adapter.ai

import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal typealias AiJobInput = ru.itmo.clothesadvisor.application.ai.AiJobInput
internal typealias SelectionInput = ru.itmo.clothesadvisor.application.ai.SelectionInput
internal typealias SelectionCandidate = ru.itmo.clothesadvisor.application.ai.SelectionCandidate

internal data class RecommendationRequested(
    val requestId: UUID,
    val requestMonth: LocalDate,
    val ownerId: Long,
    val acceptedAt: Instant,
    val startDeadline: Instant,
    val goal: AiSelectionGoal,
    val input: SelectionInput,
    val inputVersion: Int = 1,
)
