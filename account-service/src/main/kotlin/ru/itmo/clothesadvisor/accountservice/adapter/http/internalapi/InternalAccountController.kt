package ru.itmo.clothesadvisor.accountservice.adapter.http.internalapi

import org.springframework.web.bind.annotation.RestController
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.accountservice.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.accountservice.adapter.http.access.AccountAccessService
import ru.itmo.clothesadvisor.accountservice.adapter.http.user.AppUserService

@RestController
internal class InternalAccountController(
    private val users: AppUserService,
    private val access: AccountAccessService,
) : InternalAccountApi {
    override fun user(userId: Long): Mono<InternalUserResponse> =
        users.findById(userId)
            .switchIfEmpty(Mono.error(EntityNotFoundException("User not found")))
            .map { InternalUserResponse(it.id, it.login, it.role, it.status) }

    override fun stylistAccess(stylistId: Long, ownerId: Long): Mono<Void> =
        access.requireStylistAccess(stylistId, ownerId)

    override fun adminAccess(adminId: Long, ownerId: Long): Mono<Void> =
        access.requireAdminAccess(adminId, ownerId)
}
