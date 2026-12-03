package ru.itmo.clothesadvisor.application.ai

import ru.itmo.clothesadvisor.application.port.ai.JobInputStore

internal class CurrentJobInput(private val store: JobInputStore) {
    fun current(job: LockedJob): Boolean {
        val input = requireNotNull(job.input)
        if (input.sourceOutfitId != null && !store.sourceOutfitBelongsTo(job.ownerId, input.sourceOutfitId)) return false
        return input.selection.candidates.sortedBy { it.itemId }.all { store.matchesCurrentPhoto(job.ownerId, it, "AVAILABLE") }
    }
}
