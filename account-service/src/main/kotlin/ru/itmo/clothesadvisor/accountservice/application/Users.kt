package ru.itmo.clothesadvisor.accountservice.application

import ru.itmo.clothesadvisor.accountservice.application.port.*
import ru.itmo.clothesadvisor.accountservice.domain.AccessDeniedException
import ru.itmo.clothesadvisor.accountservice.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus

internal interface UserChanges : UserLookup {
    suspend fun create(login: String, passwordHash: String, role: UserRole, status: UserStatus = UserStatus.ACTIVE): AppUser
    suspend fun changePassword(id: Long, expectedVersion: Long, passwordHash: String): AppUser
    suspend fun changeRoleAndStatus(id: Long, expectedVersion: Long, role: UserRole, status: UserStatus): AppUser
}

internal class AppUsers(
    private val users: Accounts,
    private val validation: AccountInputValidation,
    private val sessions: Sessions,
    private val transactions: AccountTransactions,
) : UserChanges {
    override suspend fun create(login: String, passwordHash: String, role: UserRole, status: UserStatus): AppUser =
        transactions.write {
            validation.validateNewUser(login, passwordHash)
            users.create(login, passwordHash, role, status)
        }

    override suspend fun findById(id: Long): AppUser? = transactions.read { users.findById(id) }
    override suspend fun findByLogin(login: String): AppUser? = transactions.read { users.findByLogin(login) }

    override suspend fun changePassword(id: Long, expectedVersion: Long, passwordHash: String): AppUser =
        transactions.write {
            val user = users.lock(id) ?: throw EntityNotFoundException("User $id not found")
            if (user.version != expectedVersion) throw UserVersionConflictException(id)
            val saved = users.updatePassword(id, expectedVersion, passwordHash) ?: throw UserVersionConflictException(id)
            users.recordHistory(user)
            sessions.revokeAll(id)
            saved
        }

    override suspend fun changeRoleAndStatus(id: Long, expectedVersion: Long, role: UserRole, status: UserStatus): AppUser =
        transactions.write {
            val user = users.findById(id) ?: throw EntityNotFoundException("User $id not found")
            if (user.version != expectedVersion) throw UserVersionConflictException(id)
            if (user.role == role && user.status == status) return@write user
            val saved = users.updateRoleAndStatus(id, expectedVersion, role, status) ?: throw UserVersionConflictException(id)
            users.recordHistory(user)
            saved
        }
}

internal class UserPage(val content: List<AppUser>, val total: Long)

internal interface AdminChanges {
    suspend fun create(actorId: Long, login: String, passwordHash: String, role: UserRole): AppUser
    suspend fun setPassword(actorId: Long, id: Long, version: Long, passwordHash: String): AppUser
    suspend fun bootstrap(login: String, passwordHash: String)
}

internal class AdminUsers(
    private val users: Accounts,
    private val appUsers: UserChanges,
    private val transactions: AccountTransactions,
) : AdminChanges {
    suspend fun list(limit: Int, offset: Int): UserPage = transactions.read {
        val content = users.page(limit, offset)
        UserPage(content, users.count())
    }

    suspend fun get(id: Long): AppUser = transactions.read {
        users.findById(id) ?: throw EntityNotFoundException("User $id not found")
    }

    override suspend fun create(actorId: Long, login: String, passwordHash: String, role: UserRole): AppUser =
        transactions.write {
            requireAdmin(users.lockPair(actorId, actorId).singleOrNull())
            try {
                appUsers.create(login, passwordHash, role)
            } catch (_: DuplicateLoginException) {
                throw AdminUserConflictException()
            }
        }

    override suspend fun setPassword(actorId: Long, id: Long, version: Long, passwordHash: String): AppUser =
        transactions.write {
            requireAdmin(users.lockPair(actorId, id).find { it.id == actorId })
            appUsers.changePassword(id, version, passwordHash)
        }

    override suspend fun bootstrap(login: String, passwordHash: String): Unit = transactions.write {
        val user = users.createBootstrapAdmin(login, passwordHash) ?: users.lockByLogin(login)
        if (user != null) {
            if (user.role != UserRole.ADMIN || user.status != UserStatus.ACTIVE) throw BootstrapAdminException()
            if (user.passwordHash == "!") appUsers.changePassword(user.id, user.version, passwordHash)
        }
    }

    suspend fun update(actorId: Long, id: Long, version: Long, role: UserRole, status: UserStatus): AppUser =
        transactions.write {
            val actor = users.lockPair(actorId, id).find { it.id == actorId }
                ?: throw EntityNotFoundException("Actor not found")
            requireAdmin(actor)
            if (actorId == id && (role != UserRole.ADMIN || status != UserStatus.ACTIVE)) throw AdminUserConflictException()
            appUsers.changeRoleAndStatus(id, version, role, status)
        }

    private fun requireAdmin(actor: AppUser?) {
        if (actor?.role != UserRole.ADMIN || actor.status != UserStatus.ACTIVE) throw AccessDeniedException()
    }
}

internal class CurrentUser(private val users: UserLookup) {
    suspend fun requireActive(id: Long): AppUser {
        val user = users.findById(id) ?: throw EntityNotFoundException("Actor not found")
        if (user.status == UserStatus.BLOCKED) throw AccessDeniedException()
        return user
    }
}

internal class UserManagement(private val passwords: Passwords, private val admins: AdminChanges) {
    suspend fun create(actorId: Long, login: String, password: String, role: UserRole): AppUser =
        admins.create(actorId, login, encodeNewPassword(password), role)

    suspend fun setPassword(actorId: Long, id: Long, version: Long, password: String): AppUser =
        admins.setPassword(actorId, id, version, encodeNewPassword(password))

    suspend fun bootstrap(login: String, password: String) {
        if (login.isBlank() && password.isBlank()) return
        if (login.isBlank() || login.length > 100 || !validNewPassword(password)) {
            throw BootstrapAdminException()
        }
        admins.bootstrap(login, passwords.encode(password))
    }

    private suspend fun encodeNewPassword(password: String): String {
        require(validNewPassword(password)) {
            "Password must contain 12 to 128 characters and must not be blank"
        }
        return passwords.encode(password)
    }

    private fun validNewPassword(password: String): Boolean = password.length in 12..128 && password.isNotBlank()
}

internal class AdminUserConflictException : RuntimeException()
internal class BootstrapAdminException : RuntimeException("Initial administrator setup failed")
