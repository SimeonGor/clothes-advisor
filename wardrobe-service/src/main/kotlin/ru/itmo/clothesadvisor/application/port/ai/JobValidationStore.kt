package ru.itmo.clothesadvisor.application.port.ai

import ru.itmo.clothesadvisor.application.ai.LockedJob

import java.time.LocalDate
import java.util.UUID

internal interface JobValidationStore : JobInputStore {
    fun owner(id: UUID, month: LocalDate): Long?
    fun authorized(owner: Long): Boolean
    fun inTransaction(action: () -> Unit)
    fun lock(id: UUID): LockedJob?
}
