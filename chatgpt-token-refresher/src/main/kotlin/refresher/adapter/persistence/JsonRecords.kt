package refresher.adapter.persistence

import java.security.MessageDigest
import refresher.adapter.JsonRefreshResponse
import refresher.adapter.json
import refresher.adapter.text
import refresher.application.port.AccessProjection
import refresher.application.port.CredentialStore
import refresher.domain.Credentials
import refresher.domain.ISSUER
import refresher.domain.Login
import refresher.domain.RecordTime
import refresher.domain.RefreshState
import refresher.domain.fail
import tools.jackson.databind.JsonNode

internal class FileCredentialStore(private val records: Records) : CredentialStore {
    override fun <T> locked(action: () -> T): T = records.locked(action)

    override fun loadLogin(): Login? {
        val registration = records.read("registration.json")
        val record = records.read("credentials.json")
        if (registration == null || record == null) return null
        val registeredClientId = registration.text("client_id")
        val scopes = record.path("scopes")
        if (!scopes.isArray || scopes.any { !it.isString }) fail("invalid_record")
        val earliest = record.path("earliest_refresh_at")
        val credentials = Credentials(
            clientId = record.text("client_id"),
            issuer = record.text("issuer"),
            subject = record.text("subject"),
            accessToken = record.text("access_token"),
            refreshToken = record.text("refresh_token"),
            idToken = record.text("id_token"),
            scopes = scopes.toList().map { it.asString() },
            expiresAt = record.text("expires_at"),
            earliestRefreshAt = when {
                earliest.isMissingNode || earliest.isNull -> RecordTime.Absent
                earliest.isString && earliest.asString().isNotBlank() -> RecordTime.Text(earliest.asString())
                else -> RecordTime.Invalid
            },
        )
        // Hash the original complete object, including ordering and unknown extension fields.
        val generation = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(record))
            .joinToString("") { "%02x".format(it) }
        return Login(registeredClientId, credentials, generation)
    }

    override fun readState(): RefreshState? = records.read("refresh-state.json")?.let {
        RefreshState(it.text("generation"), it.optionalRecordText("phase"),
            it.optionalRecordText("received_at"), JsonRefreshResponse(it.path("response")))
    }

    override fun writeState(state: RefreshState) {
        val fields = linkedMapOf<String, Any?>("generation" to state.generation, "phase" to state.phase)
        if (state.phase == "pending") {
            fields["received_at"] = state.receivedAt
            fields["response"] = (state.response as JsonRefreshResponse).record
        }
        records.write("refresh-state.json", fields)
    }

    override fun save(credentials: Credentials) {
        val fields = linkedMapOf<String, Any>(
            "client_id" to credentials.clientId, "issuer" to credentials.issuer, "subject" to credentials.subject,
            "access_token" to credentials.accessToken, "refresh_token" to credentials.refreshToken,
            "id_token" to credentials.idToken, "scopes" to credentials.scopes, "expires_at" to credentials.expiresAt,
        )
        when (val earliest = credentials.earliestRefreshAt) {
            RecordTime.Absent -> Unit
            RecordTime.Invalid -> fail("invalid_record")
            is RecordTime.Text -> fields["earliest_refresh_at"] = earliest.value
        }
        records.write("credentials.json", fields)
    }

    override fun deleteState() = records.delete("refresh-state.json")
}

internal class FileAccessProjection(private val records: Records) : AccessProjection {
    override fun publish(credentials: Credentials) {
        records.write("registration.json", mapOf("client_id" to credentials.clientId))
        records.write("credentials.json", mapOf(
            "client_id" to credentials.clientId, "issuer" to ISSUER, "subject" to credentials.subject,
            "access_token" to credentials.accessToken, "scopes" to credentials.scopes,
            "expires_at" to credentials.expiresAt,
        ))
    }

    override fun clear() {
        records.delete("credentials.json")
        records.delete("registration.json")
    }
}

private fun JsonNode.optionalRecordText(name: String): String? = path(name)
    .takeIf { it.isString && it.asString().isNotBlank() }?.asString()
