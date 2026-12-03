package ru.itmo.clothesadvisor.adapter.http.capsule

import ru.itmo.clothesadvisor.adapter.capsule.CapsuleService

import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser
import ru.itmo.clothesadvisor.adapter.http.blockingAction
import ru.itmo.clothesadvisor.adapter.http.blockingCall

@Service
internal class ReactiveCapsuleService(private val capsules: CapsuleService) {
    fun create(user: CurrentUser, request: CreateCapsuleRequest, key: String?) =
        blockingCall { capsules.create(user, request, key) }

    fun list(user: CurrentUser, pageable: Pageable) = blockingCall { capsules.list(user, pageable) }

    fun get(user: CurrentUser, id: Long) = blockingCall { capsules.get(user, id) }

    fun delete(user: CurrentUser, id: Long) = blockingAction { capsules.delete(user, id) }
}
