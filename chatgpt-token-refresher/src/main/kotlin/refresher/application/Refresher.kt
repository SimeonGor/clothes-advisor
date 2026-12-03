package refresher.application

import java.time.Clock
import java.time.Instant
import refresher.application.port.AccessProjection
import refresher.application.port.CredentialStore
import refresher.application.port.TokenProvider
import refresher.domain.Credentials
import refresher.domain.Failure
import refresher.domain.ISSUER
import refresher.domain.RecordTime
import refresher.domain.RefreshResponse
import refresher.domain.RefreshState
import refresher.domain.fail
import refresher.domain.requiredScopes

internal class Refresher(
    private val privateRecords: CredentialStore,
    private val output: AccessProjection,
    private val oauth: TokenProvider,
    private val clock: Clock = Clock.systemUTC(),
) {
    // The process loop is single-threaded. Shutdown waits for the current cycle to finish.
    fun cycle(): String = try {
        privateRecords.locked {
            try { update() }
            catch (e: Exception) {
                output.clear()
                if (e is Failure) e.category else "operation_failed"
            }
        }
    } catch (e: Failure) { e.category }
    catch (_: Exception) { "storage_unavailable" }

    private fun update(): String {
        val login = privateRecords.loadLogin()
        if (login == null) {
            output.clear()
            return "login_required"
        }
        val credentials = login.credentials
        validate(credentials, login.registeredClientId)
        val generation = login.generation
        val state = privateRecords.readState()
        if (state != null && state.generation == generation) {
            when (state.phase) {
                "pending" -> return finish(state, credentials, login.registeredClientId)
                "requesting", "blocked" -> { output.clear(); return "login_required" }
                else -> fail("invalid_record")
            }
        }
        val now = clock.instant()
        val expires = Instant.parse(credentials.expiresAt)
        val earliest = when (val value = credentials.earliestRefreshAt) {
            RecordTime.Absent -> null
            RecordTime.Invalid -> fail("invalid_record")
            is RecordTime.Text -> Instant.parse(value.value)
        }
        if (expires.isAfter(now.plusSeconds(60)) || (earliest != null && now.isBefore(earliest))) {
            publish(credentials)
            return "waiting"
        }
        // A crash or lost response after this durable marker requires a new login. Never replay
        // an old refresh token whose consumption is unknown.
        privateRecords.writeState(RefreshState(generation, "requesting"))
        val response = try { oauth.refresh(credentials) }
        catch (e: Failure) {
            block(generation)
            throw e
        }
        // Persist the complete bounded response before any parsing or JWKS request can fail.
        val pending = RefreshState(generation, "pending", clock.instant().toString(), response)
        privateRecords.writeState(pending)
        return finish(pending, credentials, login.registeredClientId)
    }

    private fun finish(state: RefreshState, previous: Credentials, registeredClientId: String): String {
        val generation = state.generation
        try {
            val response = state.response ?: fail("invalid_record")
            val received = Instant.parse(state.receivedAt ?: fail("invalid_record"))
            val candidate = candidate(response, previous, received)
            response.idToken?.let { oauth.verify(it, previous, received) }
            validate(candidate, registeredClientId)
            // Keep the old identity and the prior ID token when the provider omits an ID token.
            privateRecords.save(candidate)
            privateRecords.deleteState()
            publish(candidate)
            return "refreshed"
        } catch (e: Failure) {
            output.clear()
            if (e.category == "verification_unavailable") return "verification_pending"
            block(generation)
            throw e
        } catch (_: Exception) {
            // Pending remains durable, including after a disk failure. No old refresh replay.
            output.clear()
            return "verification_pending"
        }
    }

    private fun candidate(response: RefreshResponse, previous: Credentials, received: Instant): Credentials {
        if (!response.tokenType.equals("Bearer", ignoreCase = true)) fail("invalid_response")
        val seconds = response.expiresIn
        if (seconds <= 0) fail("invalid_response")
        val expires = try { received.plusSeconds(seconds) } catch (_: Exception) { fail("invalid_response") }
        val scopes = response.scope?.split(Regex("\\s+"))?.toSet() ?: previous.scopes.toSet()
        if (!scopes.containsAll(requiredScopes)) fail("invalid_response")
        val accessToken = response.accessToken
        val refreshToken = response.refreshToken
        val idToken = response.idToken ?: previous.idToken
        val earliest = response.earliestRefreshAt?.let { RecordTime.Text(it.toString()) } ?: RecordTime.Absent
        return Credentials(previous.clientId, ISSUER, previous.subject, accessToken, refreshToken,
            idToken, scopes.sorted(), expires.toString(), earliest)
    }

    private fun validate(credentials: Credentials, registeredClientId: String) {
        if (registeredClientId.isBlank() || registeredClientId == "dynamic_agent_client" ||
            credentials.clientId != registeredClientId || credentials.issuer != ISSUER
        ) fail("invalid_record")
        if (listOf(credentials.subject, credentials.accessToken, credentials.refreshToken, credentials.idToken)
                .any { it.isBlank() }) fail("invalid_record")
        if (!credentials.scopes.containsAll(requiredScopes)) fail("invalid_record")
        Instant.parse(credentials.expiresAt)
    }

    private fun publish(credentials: Credentials) {
        if (!Instant.parse(credentials.expiresAt).isAfter(clock.instant())) { output.clear(); return }
        output.publish(credentials)
    }

    private fun block(generation: String) {
        privateRecords.writeState(RefreshState(generation, "blocked"))
        output.clear()
    }
}
