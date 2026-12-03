package ru.itmo.clothesadvisor.accountservice.application.port

import java.time.Instant
import java.util.UUID
import ru.itmo.clothesadvisor.accountservice.domain.access.AdminAccessState
import ru.itmo.clothesadvisor.accountservice.domain.auth.AuthSession
import ru.itmo.clothesadvisor.accountservice.domain.auth.RefreshTokenState
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus

internal interface AccountTransactions {
    suspend fun <T> read(block: suspend () -> T): T
    suspend fun <T> write(block: suspend () -> T): T
}

internal interface UserLookup {
    suspend fun findById(id: Long): AppUser?
    suspend fun findByLogin(login: String): AppUser?
}

internal interface Accounts : UserLookup {
    suspend fun lock(id: Long): AppUser?
    suspend fun lockByLogin(login: String): AppUser?
    suspend fun lockPair(actorId: Long, targetId: Long): List<AppUser>
    suspend fun create(login: String, passwordHash: String, role: UserRole, status: UserStatus): AppUser
    suspend fun createBootstrapAdmin(login: String, passwordHash: String): AppUser?
    suspend fun updatePassword(id: Long, version: Long, passwordHash: String): AppUser?
    suspend fun updateRoleAndStatus(id: Long, version: Long, role: UserRole, status: UserStatus): AppUser?
    suspend fun recordHistory(user: AppUser)
    suspend fun page(limit: Int, offset: Int): List<AppUser>
    suspend fun count(): Long
    suspend fun activeStylists(limit: Int, offset: Int): List<AppUser>
    suspend fun adminAccess(adminId: Long, ownerId: Long): AdminAccessState
}

internal interface AccountInputValidation {
    fun validateNewUser(login: String, passwordHash: String)
}

internal interface Sessions {
    suspend fun create(id: UUID, userId: Long, expiresAt: Instant): AuthSession
    suspend fun findToken(hash: String): RefreshTokenState?
    suspend fun insertToken(hash: String, sessionId: UUID)
    suspend fun consumeToken(hash: String)
    suspend fun revoke(sessionId: UUID)
    suspend fun revokeAll(userId: Long)
}

internal interface AccessGrants {
    suspend fun grant(ownerId: Long, stylistId: Long)
    suspend fun revoke(ownerId: Long, stylistId: Long)
    suspend fun recipients(ownerId: Long, limit: Int, offset: Int): List<AppUser>
    suspend fun clients(stylistId: Long, limit: Int, offset: Int): List<AppUser>
    suspend fun hasActiveAccess(stylistId: Long, ownerId: Long): Boolean
}

internal interface Passwords {
    suspend fun encode(password: String): String
    suspend fun matches(password: String, passwordHash: String?): Boolean
}

internal class AccessToken(val value: String, val expiresIn: Long)

internal interface AccessTokens {
    fun issue(userId: Long): AccessToken
}

internal class DuplicateLoginException : RuntimeException()
internal class UserVersionConflictException(val userId: Long) : RuntimeException("User $userId version conflict")
