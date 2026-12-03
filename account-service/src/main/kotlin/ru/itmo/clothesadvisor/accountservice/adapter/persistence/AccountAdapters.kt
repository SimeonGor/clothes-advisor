package ru.itmo.clothesadvisor.accountservice.adapter.persistence

import java.time.Instant
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Component
import org.springframework.transaction.ReactiveTransactionManager
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait
import org.springframework.transaction.support.DefaultTransactionDefinition
import ru.itmo.clothesadvisor.accountservice.application.port.*
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.user.AppUserHistory
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.access.AccessGrantRepository
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.auth.AuthSessionRepository
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.user.AppUserHistoryRepository
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.user.AppUserRepository
import ru.itmo.clothesadvisor.accountservice.adapter.observability.AccessTrace

@Component
internal class R2dbcAccountTransactions(manager: ReactiveTransactionManager) : AccountTransactions {
    private val writes = TransactionalOperator.create(manager)
    private val reads = TransactionalOperator.create(manager, DefaultTransactionDefinition().apply { isReadOnly = true })

    override suspend fun <T> read(block: suspend () -> T): T = reads.executeAndAwait { block() }
    override suspend fun <T> write(block: suspend () -> T): T = writes.executeAndAwait { block() }
}

@Component
internal class R2dbcAccounts(
    private val users: AppUserRepository,
    private val history: AppUserHistoryRepository,
) : Accounts {
    override suspend fun findById(id: Long) = users.findById(id).awaitSingleOrNull()
    override suspend fun findByLogin(login: String) = users.findByLogin(login).awaitSingleOrNull()
    override suspend fun lock(id: Long) = users.findByIdForUpdate(id).awaitSingleOrNull()
    override suspend fun lockByLogin(login: String) = users.findByLoginForUpdate(login).awaitSingleOrNull()
    override suspend fun lockPair(actorId: Long, targetId: Long) = users.findLockedRows(actorId, targetId).collectList().awaitSingle()
    override suspend fun create(login: String, passwordHash: String, role: UserRole, status: UserStatus): AppUser =
        try {
            users.create(login, passwordHash, role, status).awaitSingle()
        } catch (_: DuplicateKeyException) {
            throw DuplicateLoginException()
        }
    override suspend fun createBootstrapAdmin(login: String, passwordHash: String) =
        users.createBootstrapAdmin(login, passwordHash).awaitSingleOrNull()
    override suspend fun updatePassword(id: Long, version: Long, passwordHash: String) =
        users.updatePassword(id, version, passwordHash).awaitSingleOrNull()
    override suspend fun updateRoleAndStatus(id: Long, version: Long, role: UserRole, status: UserStatus) =
        users.updateRow(id, version, role, status).awaitSingleOrNull()
    override suspend fun recordHistory(user: AppUser) { history.insert(AppUserHistory(user)).awaitSingle() }
    override suspend fun page(limit: Int, offset: Int) = users.findPage(limit, offset).collectList().awaitSingle()
    override suspend fun count() = users.count().awaitSingle()
    override suspend fun activeStylists(limit: Int, offset: Int) = users.findActiveStylists(limit, offset).collectList().awaitSingle()
    override suspend fun adminAccess(adminId: Long, ownerId: Long) = users.findAdminAccessState(adminId, ownerId).awaitSingle()
}

@Component
internal class R2dbcSessions(private val sessions: AuthSessionRepository) : Sessions {
    override suspend fun create(id: UUID, userId: Long, expiresAt: Instant) = sessions.create(id, userId, expiresAt).awaitSingle()
    override suspend fun findToken(hash: String) = sessions.findToken(hash).awaitSingleOrNull()
    override suspend fun insertToken(hash: String, sessionId: UUID) { sessions.insertToken(hash, sessionId).awaitSingle() }
    override suspend fun consumeToken(hash: String) { sessions.consumeToken(hash).awaitSingle() }
    override suspend fun revoke(sessionId: UUID) { sessions.revoke(sessionId).awaitSingle() }
    override suspend fun revokeAll(userId: Long) { sessions.revokeAll(userId).awaitSingle() }
}

@Component
internal class R2dbcAccessGrants(private val grants: AccessGrantRepository) : AccessGrants {
    override suspend fun grant(ownerId: Long, stylistId: Long) {
        grants.grant(ownerId, stylistId, coroutineContext[AccessTrace]?.parent).awaitSingle()
    }
    override suspend fun revoke(ownerId: Long, stylistId: Long) {
        grants.revoke(ownerId, stylistId, coroutineContext[AccessTrace]?.parent).awaitSingle()
    }
    override suspend fun recipients(ownerId: Long, limit: Int, offset: Int) =
        grants.findRecipients(ownerId, limit, offset).collectList().awaitSingle()
    override suspend fun clients(stylistId: Long, limit: Int, offset: Int) =
        grants.findClients(stylistId, limit, offset).collectList().awaitSingle()
    override suspend fun hasActiveAccess(stylistId: Long, ownerId: Long) = grants.hasActiveAccess(stylistId, ownerId).awaitSingle()
}
