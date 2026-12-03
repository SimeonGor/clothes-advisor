package ru.itmo.clothesadvisor.application.port.ai

import ru.itmo.clothesadvisor.application.ai.AiJobInput
import ru.itmo.clothesadvisor.application.ai.AppliedJob
import ru.itmo.clothesadvisor.application.ai.ExecutionResult
import ru.itmo.clothesadvisor.application.ai.LockedJob

import java.time.LocalDate
import java.util.UUID

internal interface JobResultsStore : JobInputStore {
    fun isActive(id: UUID, month: LocalDate, owner: Long): Boolean
    fun authorized(owner: Long): Boolean
    fun inTransaction(action: () -> Unit)
    fun lock(id: UUID): LockedJob?
    fun markRunning(id: UUID)
    fun digest(event: ExecutionResult): ByteArray
    fun storedDigest(id: UUID): ByteArray?
    fun lockPrecipitation(id: Long): Boolean
    fun createCapsule(owner: Long, input: AiJobInput, items: List<Long>, explanation: String): Long
    fun createOutfit(owner: Long, input: AiJobInput, items: List<Long>, explanation: String): Long
    fun complete(id: UUID, result: AppliedJob, digest: ByteArray, traceparent: String?)
    fun enqueueFinalization(id: UUID)
}
