package ru.itmo.clothesadvisor.adapter.http.ai

import ru.itmo.clothesadvisor.adapter.ai.AiOutfitService

import org.springframework.stereotype.Service
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.adapter.http.outfit.OutfitResponse
import ru.itmo.clothesadvisor.adapter.http.blockingCall

@Service
internal class ReactiveAiOutfitService(private val outfits: AiOutfitService) {
    fun replace(ownerId: Long, sourceId: Long, request: CreateAiOutfitReplacementRequest, key: String? = null): Mono<OutfitResponse> =
        blockingCall { outfits.replace(ownerId, sourceId, request, key) }

    fun create(ownerId: Long, request: CreateAiOutfitRequest, key: String? = null): Mono<OutfitResponse> =
        blockingCall { outfits.create(ownerId, request, key) }
}
