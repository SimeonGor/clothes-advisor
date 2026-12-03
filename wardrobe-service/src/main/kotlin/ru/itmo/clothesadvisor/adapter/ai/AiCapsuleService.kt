package ru.itmo.clothesadvisor.adapter.ai

import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.adapter.http.ai.CreateAiCapsuleRequest
import ru.itmo.clothesadvisor.adapter.http.capsule.CapsuleResponse
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.CREATE_AI_CAPSULE
import ru.itmo.clothesadvisor.adapter.capsule.CapsuleService
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyService
import tools.jackson.core.type.TypeReference

@Service
internal class AiCapsuleService(
    private val selections: AiSelectionService,
    private val capsules: CapsuleService,
    private val idempotency: IdempotencyService,
) {
    fun create(ownerId: Long, request: CreateAiCapsuleRequest, key: String? = null): CapsuleResponse {
        selections.requireAccess(ownerId)
        return idempotency.execute(
            ownerId, CREATE_AI_CAPSULE, key, listOf(ownerId, request),
            object : TypeReference<CapsuleResponse>() {},
        ) { completion ->
            selections.select(ownerId, completion, goal = AiSelectionGoal.CAPSULE, prepare = {
                request.plan()
            }) { _, response ->
                val explanation = ru.itmo.clothesadvisor.application.ai.SelectionRules.capsuleExplanation(response.explanation)
                capsules.createAi(ownerId, request, response.itemIds, explanation)
            }
        }
    }
}
