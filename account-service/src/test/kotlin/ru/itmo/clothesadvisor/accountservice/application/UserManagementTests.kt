package ru.itmo.clothesadvisor.accountservice.application

import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.itmo.clothesadvisor.accountservice.application.port.Passwords
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus

internal class UserManagementTests {
    private val events = mutableListOf<String>()
    private val user = AppUser(2, "alice", "hash", UserRole.USER, UserStatus.ACTIVE, 1, Instant.EPOCH, Instant.EPOCH)
    private val passwords = object : Passwords {
        override suspend fun encode(password: String): String { events += "encode"; return "hash" }
        override suspend fun matches(password: String, passwordHash: String?) = error("Not used")
    }
    private val admins = object : AdminChanges {
        override suspend fun create(actorId: Long, login: String, passwordHash: String, role: UserRole): AppUser {
            events += "create"
            return user
        }
        override suspend fun setPassword(actorId: Long, id: Long, version: Long, passwordHash: String): AppUser {
            events += "reset"
            return user
        }
        override suspend fun bootstrap(login: String, passwordHash: String) { events += "bootstrap" }
    }
    private val management = UserManagement(passwords, admins)

    @Test
    fun `invalid new password precedes hashing and administrative checks for creation and reset`() = runBlocking<Unit> {
        // given
        for (password in listOf("", "shortsecret", " ".repeat(12), "s".repeat(129))) {
            // when
            val failures = listOf(
                runCatching { management.create(1, "alice", password, UserRole.USER) }.exceptionOrNull(),
                runCatching { management.setPassword(1, 2, 1, password) }.exceptionOrNull(),
            )

            // then
            failures.forEach {
                assertThat(it).isInstanceOf(IllegalArgumentException::class.java)
                    .hasMessage("Password must contain 12 to 128 characters and must not be blank")
            }
        }
        assertThat(events).isEmpty()
    }

    @Test
    fun `accepted password boundaries are hashed before all administrative operations`() = runBlocking<Unit> {
        // given
        for (password in listOf("p".repeat(12), "p".repeat(128), "  password  ")) {
            events.clear()

            // when
            management.create(1, "alice", password, UserRole.USER)
            management.setPassword(1, 2, 1, password)
            management.bootstrap("admin", password)

            // then
            assertThat(events).containsExactly("encode", "create", "encode", "reset", "encode", "bootstrap")
        }
    }

    @Test
    fun `disabled bootstrap skips validation and bad configuration keeps its safe failure`() = runBlocking<Unit> {
        // given / when
        management.bootstrap("", "")
        management.bootstrap(" ", " ")
        for ((login, password) in listOf("" to "valid-password", "admin" to "", "admin" to "shortsecret",
            "admin" to " ".repeat(12), "admin" to "p".repeat(129), "a".repeat(101) to "valid-password")) {
            val failure = runCatching { management.bootstrap(login, password) }.exceptionOrNull()

            // then
            assertThat(failure).isInstanceOf(BootstrapAdminException::class.java)
                .hasMessage("Initial administrator setup failed").hasNoCause()
        }
        assertThat(events).isEmpty()
    }
}
