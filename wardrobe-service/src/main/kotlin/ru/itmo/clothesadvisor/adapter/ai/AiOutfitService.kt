package ru.itmo.clothesadvisor.adapter.ai

import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.adapter.http.ai.CreateAiOutfitRequest
import ru.itmo.clothesadvisor.adapter.http.ai.CreateAiOutfitReplacementRequest
import ru.itmo.clothesadvisor.adapter.http.outfit.CreateOutfitRequest
import ru.itmo.clothesadvisor.adapter.http.outfit.OutfitResponse
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.CREATE_AI_OUTFIT
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.CREATE_AI_OUTFIT_REPLACEMENT
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyService
import ru.itmo.clothesadvisor.adapter.outfit.OutfitService
import tools.jackson.core.type.TypeReference

@Service
internal class AiOutfitService(
    private val selections: AiSelectionService,
    private val outfits: OutfitService,
    private val idempotency: IdempotencyService,
) {
    fun create(ownerId: Long, request: CreateAiOutfitRequest, key: String? = null): OutfitResponse {
        selections.requireAccess(ownerId)
        return idempotency.execute(
            ownerId, CREATE_AI_OUTFIT, key, listOf(ownerId, request),
            object : TypeReference<OutfitResponse>() {},
        ) { completion ->
            selections.select(ownerId, completion, prepare = { request.plan() }) { plan, response ->
                outfits.createAi(
                    ownerId,
                    CreateOutfitRequest(request.name, response.itemIds, plan.candidates.weather.toDto()),
                    plan.occasion,
                    plan.preferredStyle,
                    response.explanation,
                )
            }
        }
    }

    fun replace(
        ownerId: Long,
        sourceId: Long,
        request: CreateAiOutfitReplacementRequest,
        key: String? = null,
    ): OutfitResponse {
        selections.requireAccess(ownerId)
        return idempotency.execute(
            ownerId, CREATE_AI_OUTFIT_REPLACEMENT, key, listOf(ownerId, sourceId, request),
            object : TypeReference<OutfitResponse>() {},
        ) { completion ->
            selections.select(ownerId, completion, prepare = {
                request.plan(outfits.get(ownerId, sourceId))
            }) { plan, response ->
                outfits.createAi(
                    ownerId,
                    CreateOutfitRequest(request.name, response.itemIds, plan.candidates.weather.toDto()),
                    plan.occasion,
                    plan.preferredStyle,
                    response.explanation,
                    sourceId,
                )
            }
        }
    }
}
