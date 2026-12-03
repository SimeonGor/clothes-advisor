package refresher.application

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import refresher.application.port.AccessProjection
import refresher.application.port.CredentialStore
import refresher.application.port.TokenProvider
import refresher.domain.Credentials
import refresher.domain.Failure
import refresher.domain.ISSUER
import refresher.domain.Login
import refresher.domain.RecordTime
import refresher.domain.RefreshResponse
import refresher.domain.RefreshState
import refresher.domain.requiredScopes

internal class RefresherPolicyTest {
    private val now = Instant.parse("2026-10-20T12:00:00Z")
    private val events = mutableListOf<String>()
    private val store = MemoryStore()
    private val projection = MemoryProjection()
    private val provider = MemoryProvider()

    @Test fun `rotation checkpoints before reading response fields and publishes after private commit`() {
        // given
        val refresher = refresher()
        // when
        val status = refresher.cycle()
        // then
        assertEquals("refreshed", status)
        assertEquals(listOf("lock", "requesting", "refresh", "pending", "decode", "save", "delete-state", "publish", "unlock"), events)
        assertEquals("new-refresh", store.login.credentials.refreshToken)
        assertEquals("verified-id", store.login.credentials.idToken)
        assertEquals(now.plusSeconds(3600).toString(), projection.credentials!!.expiresAt)
    }

    @Test fun `ambiguous provider outcome blocks generation and clears previously published access`() {
        // given
        projection.credentials = store.login.credentials
        provider.refreshFailure = Failure("ambiguous_transport")
        // when
        val firstStatus = refresher().cycle()
        val restartedStatus = refresher().cycle()
        // then
        assertEquals("ambiguous_transport", firstStatus)
        assertEquals("login_required", restartedStatus)
        assertEquals(1, provider.calls)
        assertEquals("blocked", store.state!!.phase)
        assertNull(projection.credentials)
    }

    @Test fun `pending journal recovers failed private write without refreshing again`() {
        // given
        store.saveFailure = IllegalStateException("synthetic disk failure")
        // when
        assertEquals("verification_pending", refresher().cycle())
        // then
        assertEquals("pending", store.state!!.phase)
        assertEquals("old-refresh", store.login.credentials.refreshToken)
        assertNull(projection.credentials)
        // when
        store.saveFailure = null
        assertEquals("refreshed", refresher().cycle())
        // then
        assertEquals(1, provider.calls)
        assertEquals("new-refresh", store.login.credentials.refreshToken)
        assertNull(store.state)
    }

    @Test fun `pending verification uses receipt time across restart`() {
        // given
        provider.responseIdToken = "rotated-id"
        provider.verificationFailure = Failure("verification_unavailable")
        assertEquals("verification_pending", refresher().cycle())
        // when
        provider.verificationFailure = null
        assertEquals("refreshed", refresher(now.plusSeconds(700)).cycle())
        // then
        assertEquals(1, provider.calls)
        assertEquals(listOf(now, now), provider.verificationTimes)
        assertEquals("rotated-id", store.login.credentials.idToken)
    }

    @Test fun `refresh begins at sixty second boundary and earliest time suppresses expired projection`() {
        // given
        store.login = login(now.plusSeconds(61))
        // when / then
        assertEquals("waiting", refresher().cycle())
        assertEquals(0, provider.calls)
        assertNotNull(projection.credentials)
        assertEquals("refreshed", refresher(now.plusSeconds(1)).cycle())
        assertEquals(1, provider.calls)
        // given
        store.login = login(now, RecordTime.Text(now.plusSeconds(10).toString()))
        // when / then
        assertEquals("waiting", refresher().cycle())
        assertNull(projection.credentials)
        assertEquals(1, provider.calls)
        assertEquals("refreshed", refresher(now.plusSeconds(10)).cycle())
        assertEquals(2, provider.calls)
    }

    @Test fun `blocked generation takes precedence over malformed optional refresh time`() {
        // given
        store.login = login(now, RecordTime.Invalid)
        store.state = RefreshState("generation", "requesting")
        // when / then
        assertEquals("login_required", refresher().cycle())
        assertEquals(0, provider.calls)
        assertNull(projection.credentials)
    }

    private fun refresher(at: Instant = now) = Refresher(store, projection, provider, Clock.fixed(at, ZoneOffset.UTC))

    private fun login(expires: Instant = now.plusSeconds(30), earliest: RecordTime = RecordTime.Absent) = Login(
        "issued", Credentials("issued", ISSUER, "same-user", "old-access", "old-refresh", "verified-id",
            (requiredScopes + "openid").sorted(), expires.toString(), earliest), "generation",
    )

    private inner class MemoryStore : CredentialStore {
        var login = login()
        var state: RefreshState? = null
        var saveFailure: RuntimeException? = null
        override fun <T> locked(action: () -> T): T {
            events += "lock"
            return try { action() } finally { events += "unlock" }
        }
        override fun loadLogin() = login
        override fun readState() = state
        override fun writeState(state: RefreshState) { events += state.phase!!; this.state = state }
        override fun save(credentials: Credentials) {
            events += "save"
            saveFailure?.let { throw it }
            login = Login(login.registeredClientId, credentials, "rotated-generation")
        }
        override fun deleteState() { events += "delete-state"; state = null }
    }

    private inner class MemoryProjection : AccessProjection {
        var credentials: Credentials? = null
        override fun publish(credentials: Credentials) { events += "publish"; this.credentials = credentials }
        override fun clear() { events += "clear"; credentials = null }
    }

    private inner class MemoryProvider : TokenProvider {
        var calls = 0
        var refreshFailure: Failure? = null
        var verificationFailure: Failure? = null
        var responseIdToken: String? = null
        val verificationTimes = mutableListOf<Instant>()
        override fun refresh(credentials: Credentials): RefreshResponse {
            events += "refresh"
            calls++
            refreshFailure?.let { throw it }
            return object : RefreshResponse {
                override val tokenType: String get() { events += "decode"; return "Bearer" }
                override val expiresIn = 3600L
                override val scope: String? = null
                override val accessToken = "new-access"
                override val refreshToken = "new-refresh"
                override val idToken = responseIdToken
                override val earliestRefreshAt: Instant? = null
            }
        }
        override fun verify(idToken: String, previous: Credentials, received: Instant) {
            verificationTimes += received
            verificationFailure?.let { throw it }
        }
    }
}
