package ru.itmo.clothesadvisor.adapter.ai

import java.time.LocalDate
import java.util.UUID
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.adapter.persistence.ai.AiJobRepository
import ru.itmo.clothesadvisor.application.ai.*
import ru.itmo.clothesadvisor.application.port.ai.*

internal typealias JobInputConflict = JobInputChanged

@Service
internal class AiJobValidation(
    private val jobs: AiJobRepository, private val selections: AiSelectionService,
    manager: PlatformTransactionManager,
) {
    private val transaction = TransactionTemplate(manager)
    private val useCase = ValidateAiJob(object : JobValidationStore {
        override fun owner(id: UUID, month: LocalDate) = jobs.findOwner(id, month)
        override fun authorized(owner: Long) = this@AiJobValidation.authorized(owner)
        override fun inTransaction(action: () -> Unit) = transaction.executeWithoutResult { action() }
        override fun lock(id: UUID) = jobs.lock(id)
        override fun sourceOutfitBelongsTo(ownerId: Long, id: Long) = jobs.sourceOutfitBelongsTo(ownerId, id)
        override fun matchesCurrentPhoto(ownerId: Long, candidate: SelectionCandidate, requiredAvailability: String) = jobs.matchesCurrentPhoto(ownerId, candidate, requiredAvailability)
    })

    fun validate(id: UUID, month: LocalDate) {
        useCase.validate(id, month)
    }

    // Account calls run before any local transaction. Transport failures propagate for retry.
    fun authorized(owner: Long) = SelectionRules.authorized { selections.requireAccess(owner) }
}
