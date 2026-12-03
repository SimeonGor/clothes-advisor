package ru.itmo.clothesadvisor.application.ai

internal data class SelectionPlan(
    val candidates: CandidateCriteria,
    val occasion: String?,
    val preferredStyle: String?,
)
