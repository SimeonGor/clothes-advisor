package ru.itmo.clothesadvisor.adapter.http.ai

import ru.itmo.clothesadvisor.adapter.ai.AiCapsuleService

import org.springframework.stereotype.Service
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.adapter.http.capsule.CapsuleResponse
import ru.itmo.clothesadvisor.adapter.http.blockingCall

@Service
internal class ReactiveAiCapsuleService(private val capsules: AiCapsuleService) {
    fun create(ownerId: Long, request: CreateAiCapsuleRequest, key: String? = null): Mono<CapsuleResponse> =
        blockingCall { capsules.create(ownerId, request, key) }
}
