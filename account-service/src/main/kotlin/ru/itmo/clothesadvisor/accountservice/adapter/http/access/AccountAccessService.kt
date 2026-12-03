package ru.itmo.clothesadvisor.accountservice.adapter.http.access

import kotlinx.coroutines.reactor.mono
import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.accountservice.application.AccountAccess

@Service
internal class AccountAccessService(private val access: AccountAccess) {
    fun requireAdminAccess(adminId: Long, ownerId: Long) = mono { access.requireAdminAccess(adminId, ownerId) }.then()
    fun requireStylistAccess(stylistId: Long, ownerId: Long) = mono { access.requireStylistAccess(stylistId, ownerId) }.then()
}
