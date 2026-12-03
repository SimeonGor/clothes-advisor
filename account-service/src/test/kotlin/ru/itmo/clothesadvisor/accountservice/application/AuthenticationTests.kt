package ru.itmo.clothesadvisor.accountservice.application

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import ru.itmo.clothesadvisor.accountservice.application.port.*
import ru.itmo.clothesadvisor.accountservice.domain.auth.RefreshTokenState
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus

internal class AuthenticationTests {
    private val now = Instant.parse("2026-01-01T00:00:00Z")
    private val sessionId = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val users = mock(Accounts::class.java)
    private val sessions = mock(Sessions::class.java)
    private val passwords = mock(Passwords::class.java)
    private val events = mutableListOf<String>()
    private val transactions = object : AccountTransactions {
        override suspend fun <T> read(block: suspend () -> T) = block()
        override suspend fun <T> write(block: suspend () -> T): T {
            events += "begin"
            try {
                val value = block()
                events += "commit"
                return value
            } catch (error: Throwable) {
                events += "rollback"
                throw error
            }
        }
    }
    private val tokens = object : AccessTokens {
        override fun issue(userId: Long): AccessToken {
            events += "access-token"
            return AccessToken("access-$userId", 300)
        }
    }
    private val authentication = Authentication(Credentials(users, passwords), tokens,
        Clock.fixed(now, ZoneOffset.UTC), users, sessions, Duration.ofDays(30), transactions)

    @Test
    fun `reuse revokes after user lock and commits before returning invalid credentials`() = runBlocking {
        // given
        `when`(sessions.findToken(anyString())).thenReturn(state(), state(used = now))
        `when`(users.lock(7)).thenAnswer { events += "user-lock"; user() }
        `when`(sessions.revoke(sessionId)).thenAnswer { events += "revoke"; Unit }

        // when
        val error = runCatching { authentication.refresh("r".repeat(43)) }.exceptionOrNull()

        // then
        assertThat(error).isInstanceOf(InvalidCredentialsException::class.java)
        assertThat(events).containsExactly("begin", "user-lock", "revoke", "commit")
        verify(sessions, never()).consumeToken(anyString())
    }

    @Test
    fun `rotation rereads token under lock and keeps original session expiry`() = runBlocking {
        // given
        `when`(sessions.findToken(anyString())).thenReturn(state())
        `when`(users.lock(7)).thenAnswer { events += "user-lock"; user() }
        `when`(sessions.consumeToken(anyString())).thenAnswer { events += "consume"; Unit }

        // when
        val result = authentication.refresh("r".repeat(43))

        // then
        assertThat(result.expiresAt).isEqualTo(now.plusSeconds(600))
        assertThat(result.refreshToken).matches("[A-Za-z0-9_-]{43}")
        assertThat(result.accessToken.value).isEqualTo("access-7")
        assertThat(events).containsExactly("begin", "user-lock", "consume", "access-token", "commit")
        verify(sessions).insertToken(anyString(), org.mockito.ArgumentMatchers.eq(sessionId) ?: sessionId)
    }

    @Test
    fun `password change between verification and user lock prevents session issuance`() = runBlocking {
        // given
        `when`(users.findByLogin("alice")).thenReturn(user())
        `when`(passwords.matches("password", "old-hash")).thenReturn(true)
        `when`(users.lock(7)).thenReturn(user(hash = "new-hash"))

        // when
        val error = runCatching { authentication.login("alice", "password") }.exceptionOrNull()

        // then
        assertThat(error).isInstanceOf(InvalidCredentialsException::class.java)
        assertThat(events).containsExactly("begin", "commit")
        verifyNoInteractions(sessions)
    }

    @Test
    fun `revoked expired blocked and malformed refresh tokens cannot be consumed`() = runBlocking {
        // given
        val invalidStates = listOf(state(revoked = now), state(expiry = now))
        `when`(users.lock(7)).thenReturn(user())
        for (invalid in invalidStates) {
            `when`(sessions.findToken(anyString())).thenReturn(invalid)
            // when / then
            assertThat(runCatching { authentication.refresh("r".repeat(43)) }.exceptionOrNull())
                .isInstanceOf(InvalidCredentialsException::class.java)
        }
        `when`(sessions.findToken(anyString())).thenReturn(state())
        `when`(users.lock(7)).thenReturn(user(status = UserStatus.BLOCKED))
        assertThat(runCatching { authentication.refresh("r".repeat(43)) }.exceptionOrNull())
            .isInstanceOf(InvalidCredentialsException::class.java)
        assertThat(runCatching { authentication.refresh("malformed") }.exceptionOrNull())
            .isInstanceOf(InvalidCredentialsException::class.java)
        verify(sessions, never()).consumeToken(anyString())
    }

    private fun state(used: Instant? = null, revoked: Instant? = null, expiry: Instant = now.plusSeconds(600)) =
        RefreshTokenState(sessionId, 7, expiry, revoked, used)
    private fun user(hash: String = "old-hash", status: UserStatus = UserStatus.ACTIVE) =
        AppUser(7, "alice", hash, UserRole.USER, status, 1, now, now)
}
