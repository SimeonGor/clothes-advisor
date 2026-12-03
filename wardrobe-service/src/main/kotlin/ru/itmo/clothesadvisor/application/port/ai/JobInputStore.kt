package ru.itmo.clothesadvisor.application.port.ai

import ru.itmo.clothesadvisor.application.ai.SelectionCandidate

internal interface JobInputStore {
    fun sourceOutfitBelongsTo(ownerId: Long, id: Long): Boolean
    fun matchesCurrentPhoto(ownerId: Long, candidate: SelectionCandidate, requiredAvailability: String): Boolean
}
