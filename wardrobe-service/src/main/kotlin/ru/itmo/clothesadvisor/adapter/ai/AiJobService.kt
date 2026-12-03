package ru.itmo.clothesadvisor.adapter.ai

import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.adapter.http.ai.*
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation
import ru.itmo.clothesadvisor.adapter.persistence.ai.AiJobRepository
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyService
import ru.itmo.clothesadvisor.adapter.outfit.OutfitService
import tools.jackson.core.type.TypeReference
import ru.itmo.clothesadvisor.application.ai.*
import ru.itmo.clothesadvisor.application.port.ai.*
import ru.itmo.clothesadvisor.application.outfit.Weather

@Service
internal class AiJobService(
    private val jobs: AiJobRepository,
    private val outfits: OutfitService,
    private val selections: AiSelectionService,
    private val idempotency: IdempotencyService,
    transactionManager: PlatformTransactionManager,
    @param:Value("\${app.ai.queue-capacity:5}") private val capacity: Int,
) {
    private val read = TransactionTemplate(transactionManager).apply {
        isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
        isReadOnly = true
    }
    private val write = TransactionTemplate(transactionManager).apply {
        isolationLevel = TransactionDefinition.ISOLATION_READ_COMMITTED
    }
    fun outfit(ownerId: Long, request: CreateAiOutfitRequest, key: String?) =
        accept(ownerId, key, request, QueuedSelection.Outfit(request.name, request.plan()))

    fun replacement(ownerId: Long, sourceId: Long, request: CreateAiOutfitReplacementRequest, key: String?) =
        accept(ownerId, key, request, QueuedSelection.Replacement(request.name, sourceId,
            request.candidateItemIds, request.replaceItemIds))

    fun capsule(ownerId: Long, request: CreateAiCapsuleRequest, key: String?) =
        accept(ownerId, key, request, QueuedSelection.Capsule(request.name, request.plan()))

    private fun accept(ownerId: Long, key: String?, payload: Any, request: QueuedSelection): JobAccepted {
        selections.requireAccess(ownerId)
        val sourceId = request.sourceId
        val fingerprintPayload = if (sourceId == null) listOf(ownerId, payload) else listOf(ownerId, sourceId, payload)
        return idempotency.execute(
            ownerId, IdempotencyOperation.valueOf(request.kind.operation), key, fingerprintPayload,
            object : TypeReference<JobAccepted>() {}, responseStatus = HttpStatus.ACCEPTED.value(),
        ) { completion ->
            val input = read.execute { prepareInput(ownerId, request) }
            write.execute {
                completion.commit {
                    // READ COMMITTED observes the previous admission lock owner's commit.
                    jobs.lockAdmission()
                    if (jobs.activeCount() >= capacity) throw QueueFull()

                    jobs.insertAccepted(ownerId, AiJobType.valueOf(request.kind.name), request.kind.goal, input)
                }
            }
        }
    }

    private fun prepareInput(ownerId: Long, request: QueuedSelection): AiJobInput {
        val plan = when (request) {
            is QueuedSelection.Outfit -> request.plan
            is QueuedSelection.Capsule -> request.plan
            is QueuedSelection.Replacement -> {
                val source = outfits.get(ownerId, request.sourceId)
                val (required, excluded) = SelectionRules.replacement(source.itemIds, request.replaceItemIds)
                SelectionPlan(
                    CandidateCriteria(
                        Weather(source.weather.temperatureC, source.weather.precipitationTypeId, source.weather.windSpeedMps),
                        request.candidateItemIds, required, excluded,
                    ),
                    source.occasion, source.preferredStyle,
                )
            }
        }
        return AiJobInput(request.name, request.sourceId,
            plan.candidates.weather.precipitationTypeId, selections.snapshot(ownerId, plan))
    }

    fun get(user: CurrentUser, jobId: UUID): AiJobResponse {
        requireUser(user)
        return jobs.get(user.id, jobId)
    }

    fun list(user: CurrentUser, page: Int, size: Int): Pair<List<AiJobResponse>, Long> {
        requireUser(user)
        return read.execute { jobs.list(user.id, page, size) to jobs.count(user.id) }
    }

    private fun requireUser(user: CurrentUser) {
        ru.itmo.clothesadvisor.application.access.UserAccess.requireRole(user.role.name, "USER")
    }
}
