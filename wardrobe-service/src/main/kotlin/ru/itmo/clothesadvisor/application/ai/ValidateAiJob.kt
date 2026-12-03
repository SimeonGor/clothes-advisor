package ru.itmo.clothesadvisor.application.ai

import ru.itmo.clothesadvisor.application.port.ai.JobValidationStore

import java.time.LocalDate
import java.util.UUID
import ru.itmo.clothesadvisor.domain.AccessDeniedException
import ru.itmo.clothesadvisor.domain.EntityNotFoundException

internal class JobInputChanged : RuntimeException()
internal class ValidateAiJob(private val store: JobValidationStore) {
    fun validate(id: UUID, month: LocalDate) {
        val owner = store.owner(id, month) ?: throw EntityNotFoundException()
        if (!store.authorized(owner)) throw AccessDeniedException()
        store.inTransaction {
            val job = store.lock(id) ?: throw EntityNotFoundException()
            if (job.ownerId != owner || job.month != month || !job.active || job.expired || !CurrentJobInput(store).current(job)) {
                throw JobInputChanged()
            }
        }
    }
}
