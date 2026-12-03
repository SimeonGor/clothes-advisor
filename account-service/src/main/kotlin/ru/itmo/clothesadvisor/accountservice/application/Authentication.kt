package ru.itmo.clothesadvisor.accountservice.application

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.HexFormat
import java.util.UUID
import ru.itmo.clothesadvisor.accountservice.application.port.*
import ru.itmo.clothesadvisor.accountservice.domain.AccessDeniedException
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole

internal class Credentials(private val users: UserLookup, private val passwords: Passwords) {
    suspend fun authenticate(login: String, password: String): AppUser {
        val user = users.findByLogin(login)
        val matched = passwords.matches(password, user?.passwordHash)
        if (user == null || !matched || user.status != UserStatus.ACTIVE) throw InvalidCredentialsException()
        return user
    }
}

internal class Authentication(
    private val credentials: Credentials,
    private val tokens: AccessTokens,
    private val clock: Clock,
    private val users: Accounts,
    private val sessions: Sessions,
    private val refreshTokenTtl: Duration,
    private val transactions: AccountTransactions,
) {
    private val random = SecureRandom()

    suspend fun login(login: String, password: String): SessionAuthentication {
        val verified = credentials.authenticate(login, password)
        return transactions.write {
            val user = users.lock(verified.id)
            if (user == null || user.status != UserStatus.ACTIVE || user.passwordHash != verified.passwordHash) {
                null
            } else {
                val session = sessions.create(UUID.randomUUID(), user.id, clock.instant().plus(refreshTokenTtl))
                issue(session.id, user.id, session.expiresAt)
            }
        } ?: throw InvalidCredentialsException()
    }

    suspend fun refresh(token: String?): SessionAuthentication {
        val hash = tokenHash(token) ?: throw InvalidCredentialsException()
        val initial = sessions.findToken(hash) ?: throw InvalidCredentialsException()
        val result = transactions.write {
            // Password reset takes the same user lock; never lock a session first.
            val user = users.lock(initial.userId) ?: return@write null
            val current = sessions.findToken(hash) ?: return@write null
            if (current.usedAt != null) {
                sessions.revoke(current.sessionId)
                // Return normally so the revocation commits before rejecting token reuse.
                null
            } else if (current.revokedAt != null || !current.expiresAt.isAfter(clock.instant()) ||
                user.status != UserStatus.ACTIVE) {
                null
            } else {
                sessions.consumeToken(hash)
                issue(current.sessionId, user.id, current.expiresAt)
            }
        }
        return result ?: throw InvalidCredentialsException()
    }

    suspend fun logout(token: String?) {
        val hash = tokenHash(token) ?: return
        val initial = sessions.findToken(hash) ?: return
        transactions.write {
            if (users.lock(initial.userId) != null) {
                sessions.findToken(hash)?.let { sessions.revoke(it.sessionId) }
            }
        }
    }

    suspend fun currentAccount(userId: Long): AppUser {
        val user = users.findById(userId) ?: throw InvalidCredentialsException()
        if (user.status != UserStatus.ACTIVE) throw AccessDeniedException()
        return user
    }

    suspend fun principal(userId: Long): PrincipalAccess {
        val user = users.findById(userId) ?: throw InvalidCredentialsException()
        return PrincipalAccess(user.role.takeIf { user.status == UserStatus.ACTIVE })
    }

    private suspend fun issue(sessionId: UUID, userId: Long, expiresAt: Instant): SessionAuthentication {
        val raw = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        sessions.insertToken(hash(raw), sessionId)
        return SessionAuthentication(tokens.issue(userId), raw, expiresAt)
    }

    private fun tokenHash(token: String?): String? =
        if (token != null && token.matches(Regex("[A-Za-z0-9_-]{43}"))) hash(token) else null

    private fun hash(token: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.US_ASCII)))
}

internal class SessionAuthentication(val accessToken: AccessToken, val refreshToken: String, val expiresAt: Instant)
internal class PrincipalAccess(val role: UserRole?)
internal class InvalidCredentialsException : RuntimeException("Invalid credentials")
