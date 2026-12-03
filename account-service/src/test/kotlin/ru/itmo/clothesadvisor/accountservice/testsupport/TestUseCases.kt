package ru.itmo.clothesadvisor.accountservice.testsupport

import jakarta.validation.Validator
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.mockito.Mockito.mock
import org.springframework.dao.DuplicateKeyException
import ru.itmo.clothesadvisor.accountservice.application.*
import ru.itmo.clothesadvisor.accountservice.application.port.*
import ru.itmo.clothesadvisor.accountservice.adapter.security.ScheduledPasswords
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.access.AccessGrantRepository
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.auth.AuthSessionRepository
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.user.AppUserHistoryRepository
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.user.AppUserRepository
import ru.itmo.clothesadvisor.accountservice.adapter.http.access.AccessGrantService
import ru.itmo.clothesadvisor.accountservice.adapter.http.access.AccountAccessService
import ru.itmo.clothesadvisor.accountservice.adapter.security.PasswordService
import ru.itmo.clothesadvisor.accountservice.adapter.http.user.AppUserService
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.R2dbcAccessGrants
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.R2dbcAccounts
import ru.itmo.clothesadvisor.accountservice.adapter.persistence.R2dbcSessions
import ru.itmo.clothesadvisor.accountservice.adapter.validation.ValidatedAccountInput

// Unit tests keep the real application and persistence adapters; only transaction IO is omitted.
internal object DirectTransactions : AccountTransactions {
    override suspend fun <T> read(block: suspend () -> T): T = block()
    override suspend fun <T> write(block: suspend () -> T): T = block()
}

internal fun testAppUserService(users: AppUserRepository, history: AppUserHistoryRepository,
                                validator: Validator, sessions: AuthSessionRepository) =
    AppUserService(AppUsers(R2dbcAccounts(users, history), ValidatedAccountInput(validator), R2dbcSessions(sessions), DirectTransactions))

internal fun testAdminUsers(users: AppUserRepository, appUsers: AppUserService) =
    AdminUsers(R2dbcAccounts(users, mock(AppUserHistoryRepository::class.java)), ServiceUsers(appUsers), DirectTransactions)

internal fun testAccessGrantService(grants: AccessGrantRepository, users: AppUserService): AccessGrantService {
    val lookup = ServiceUsers(users)
    return AccessGrantService(ManageAccess(R2dbcAccessGrants(grants), lookup, CurrentUser(lookup), DirectTransactions))
}

internal fun testAccountAccessService(users: AppUserRepository, grants: AccessGrantRepository) =
    AccountAccessService(AccountAccess(R2dbcAccounts(users, mock(AppUserHistoryRepository::class.java)), R2dbcAccessGrants(grants)))

internal fun testCredentials(users: AppUserRepository, passwords: PasswordService) =
    Credentials(R2dbcAccounts(users, mock(AppUserHistoryRepository::class.java)), ScheduledPasswords(passwords))

private class ServiceUsers(private val users: AppUserService) : UserChanges {
    override suspend fun findById(id: Long) = users.findById(id).awaitSingleOrNull()
    override suspend fun findByLogin(login: String) = users.findByLogin(login).awaitSingleOrNull()
    override suspend fun create(login: String, passwordHash: String, role: UserRole, status: UserStatus): AppUser = try {
        users.create(login, passwordHash, role, status).awaitSingle()
    } catch (_: DuplicateKeyException) {
        throw DuplicateLoginException()
    }
    override suspend fun changePassword(id: Long, expectedVersion: Long, passwordHash: String) =
        users.changePassword(id, expectedVersion, passwordHash).awaitSingle()
    override suspend fun changeRoleAndStatus(id: Long, expectedVersion: Long, role: UserRole, status: UserStatus) =
        users.changeRoleAndStatus(id, expectedVersion, role, status).awaitSingle()
}

// Coroutine debug recovery may copy an exception to attach suspend frames; its cause retains the original.
internal fun propagatesFailure(actual: Throwable, original: Throwable): Boolean =
    actual === original || (actual.javaClass == original.javaClass && actual.message == original.message && actual.cause === original)
