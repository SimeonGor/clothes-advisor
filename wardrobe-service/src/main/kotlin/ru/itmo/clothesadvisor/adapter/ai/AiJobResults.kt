package ru.itmo.clothesadvisor.adapter.ai

import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.application.ai.*
import ru.itmo.clothesadvisor.application.port.ai.*
import ru.itmo.clothesadvisor.adapter.http.ai.CreateAiCapsuleRequest
import ru.itmo.clothesadvisor.adapter.http.outfit.CreateOutfitRequest
import ru.itmo.clothesadvisor.adapter.http.outfit.OutfitWeatherDto
import ru.itmo.clothesadvisor.adapter.persistence.ai.AiJobRepository
import ru.itmo.clothesadvisor.adapter.capsule.CapsuleService
import ru.itmo.clothesadvisor.adapter.outfit.OutfitService
import tools.jackson.databind.json.JsonMapper

internal typealias AiExecutionEvent = ExecutionResult
internal typealias AppliedAiJob = AppliedJob

@Service
internal class AiJobResults(
    private val jobs: AiJobRepository, private val validation: AiJobValidation,
    private val outfits: OutfitService, private val capsules: CapsuleService,
    private val mapper: JsonMapper, manager: PlatformTransactionManager,
) {
    private val transaction = TransactionTemplate(manager)
    private val useCase = ApplyAiJob(object : JobResultsStore {
        override fun isActive(id: UUID, month: LocalDate, owner: Long) = jobs.isActive(id, month, owner)
        override fun authorized(owner: Long) = validation.authorized(owner)
        override fun inTransaction(action: () -> Unit) = transaction.executeWithoutResult { action() }
        override fun lock(id: UUID) = jobs.lock(id)
        override fun markRunning(id: UUID) = jobs.markRunning(id)
        override fun digest(event: ExecutionResult) = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(
            listOf(event.outcome, event.items, event.explanation, event.errorCode)))
        override fun storedDigest(id: UUID) = jobs.storedDigest(id)
        override fun sourceOutfitBelongsTo(ownerId: Long, id: Long) = jobs.sourceOutfitBelongsTo(ownerId, id)
        override fun matchesCurrentPhoto(ownerId: Long, candidate: SelectionCandidate, requiredAvailability: String) = jobs.matchesCurrentPhoto(ownerId, candidate, requiredAvailability)
        override fun lockPrecipitation(id: Long) = jobs.lockPrecipitation(id)
        override fun createCapsule(owner: Long, input: AiJobInput, items: List<Long>, explanation: String): Long {
            val selection = input.selection
            return capsules.createAi(owner, CreateAiCapsuleRequest(input.name, input.weather(),
                occasion = selection.occasion, preferredStyle = selection.preferredStyle), items, explanation).id
        }
        override fun createOutfit(owner: Long, input: AiJobInput, items: List<Long>, explanation: String): Long {
            val selection = input.selection
            return outfits.createAi(owner, CreateOutfitRequest(input.name, items, input.weather()), selection.occasion,
                selection.preferredStyle, explanation, input.sourceOutfitId).id
        }
        override fun complete(id: UUID, result: AppliedJob, digest: ByteArray, traceparent: String?) = jobs.complete(id, result, digest, traceparent)
        override fun enqueueFinalization(id: UUID) = jobs.enqueueFinalization(id)
    })

    fun apply(event: AiExecutionEvent, traceparent: String? = null, onRejected: (String) -> Unit) = useCase.apply(event, traceparent, onRejected)

    private fun AiJobInput.weather() = OutfitWeatherDto(selection.weather.temperatureC, precipitationTypeId, selection.weather.windSpeedMps)
}
