package ru.itmo.clothesadvisor.application.ai

import ru.itmo.clothesadvisor.application.port.ai.JobResultsStore

import java.time.LocalDate
import java.util.UUID

internal data class ExecutionResult(val id: UUID, val month: LocalDate, val owner: Long,
    val outcome: String?, val items: List<Long>, val explanation: String?, val errorCode: String?)
internal data class AppliedJob(val status: String, val type: String? = null, val id: Long? = null, val error: String? = null)
internal data class LockedJob(val ownerId: Long, val month: LocalDate, val type: String, val status: String,
    val input: AiJobInput?, val expired: Boolean) {
    val active get() = status == "QUEUED" || status == "RUNNING"
}
internal class ApplyAiJob(private val store: JobResultsStore) {
    fun apply(event: ExecutionResult, traceparent: String?, onRejected: (String) -> Unit) {
        val authorized = if (event.outcome == "SUCCEEDED" && store.isActive(event.id, event.month, event.owner)) {
            store.authorized(event.owner)
        } else null
        store.inTransaction {
            val job = store.lock(event.id)
            if (job == null || job.ownerId != event.owner || job.month != event.month) {
                onRejected("job_mismatch")
                return@inTransaction
            }
            if (event.outcome == null) {
                store.markRunning(event.id)
                return@inTransaction
            }
            val digest = store.digest(event)
            if (!job.active) {
                val prior = store.storedDigest(event.id)
                if (prior != null && prior.contentEquals(digest)) store.enqueueFinalization(event.id)
                else onRejected("terminal_result_conflict")
                return@inTransaction
            }
            val applied = when (event.outcome) {
                "FAILED", "UNKNOWN" -> AppliedJob(event.outcome, error = event.errorCode)
                else -> success(job, event, checkNotNull(authorized))
            }
            if (applied.error == "invalid_ai_response" && event.outcome == "SUCCEEDED") onRejected("invalid_ai_response")
            store.complete(event.id, applied, digest, traceparent)
            store.enqueueFinalization(event.id)
        }
    }
    private fun success(job: LockedJob, event: ExecutionResult, authorized: Boolean): AppliedJob {
        if (!authorized) return AppliedJob("FAILED", error = "access_revoked")
        val input = requireNotNull(job.input)
        val selection = input.selection
        val ids = event.items
        val explanation = event.explanation
        if (ids.isEmpty() || ids.toSet().size != ids.size ||
            !selection.candidates.map { it.itemId }.containsAll(ids) || !ids.containsAll(selection.requiredItemIds) ||
            (job.type == "OUTFIT_REPLACEMENT" && ids.all { it in selection.requiredItemIds }) ||
            explanation.isNullOrBlank() || explanation.length > 2000 || '\u0000' in explanation
        ) return AppliedJob("FAILED", error = "invalid_ai_response")
        if (!CurrentJobInput(store).current(job) || !store.lockPrecipitation(input.precipitationTypeId)) return AppliedJob("FAILED", error = "source_changed")
        return if (job.type == "CAPSULE_SELECTION") {
            AppliedJob("SUCCEEDED", "CAPSULE", store.createCapsule(job.ownerId, input, ids, explanation))
        } else AppliedJob("SUCCEEDED", "OUTFIT", store.createOutfit(job.ownerId, input, ids, explanation))
    }
}
