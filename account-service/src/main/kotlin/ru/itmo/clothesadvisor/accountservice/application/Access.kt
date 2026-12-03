package ru.itmo.clothesadvisor.accountservice.application

import ru.itmo.clothesadvisor.accountservice.application.port.AccessGrants
import ru.itmo.clothesadvisor.accountservice.application.port.Accounts
import ru.itmo.clothesadvisor.accountservice.application.port.AccountTransactions
import ru.itmo.clothesadvisor.accountservice.application.port.UserLookup
import ru.itmo.clothesadvisor.accountservice.domain.AccessDeniedException
import ru.itmo.clothesadvisor.accountservice.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus

internal class ManageAccess(
    private val grants: AccessGrants,
    private val users: UserLookup,
    private val currentUser: CurrentUser,
    private val transactions: AccountTransactions,
) {
    suspend fun grant(ownerId: Long, stylistId: Long): Unit = transactions.write {
        currentUser.requireActive(ownerId)
        val stylist = users.findById(stylistId)
        if (stylist?.role != UserRole.STYLIST || stylist.status != UserStatus.ACTIVE) {
            throw EntityNotFoundException("Stylist not found")
        }
        grants.grant(ownerId, stylistId)
    }

    suspend fun revoke(ownerId: Long, stylistId: Long): Unit = transactions.write {
        currentUser.requireActive(ownerId)
        grants.revoke(ownerId, stylistId)
    }

    suspend fun recipients(ownerId: Long, limit: Int, offset: Int): List<AppUser> = transactions.read {
        currentUser.requireActive(ownerId)
        grants.recipients(ownerId, limit, offset)
    }

    suspend fun clients(stylistId: Long, limit: Int, offset: Int): List<AppUser> = transactions.read {
        currentUser.requireActive(stylistId)
        grants.clients(stylistId, limit, offset)
    }
}

internal class AccountAccess(private val users: Accounts, private val grants: AccessGrants) {
    suspend fun requireAdminAccess(adminId: Long, ownerId: Long) {
        val state = users.adminAccess(adminId, ownerId)
        if (!state.adminAllowed) throw AccessDeniedException()
        if (!state.ownerExists) throw EntityNotFoundException("Owner not found")
    }

    suspend fun requireStylistAccess(stylistId: Long, ownerId: Long) {
        if (!grants.hasActiveAccess(stylistId, ownerId)) throw EntityNotFoundException("Stylist access not found")
    }
}
