package refresher.adapter

import java.time.Instant
import refresher.domain.RefreshResponse
import refresher.domain.fail
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

internal val json = JsonMapper.builder()
    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
    .build()
internal const val MAX_BYTES = 65_536

internal fun JsonNode.text(name: String): String = path(name)
    .takeIf { it.isString && it.asString().isNotBlank() }?.asString() ?: fail("invalid_record")

internal class JsonRefreshResponse(val record: JsonNode) : RefreshResponse {
    override val tokenType: String get() = record.text("token_type")
    override val expiresIn: Long get() {
        val seconds = record.path("expires_in")
        if (!seconds.isIntegralNumber || !seconds.canConvertToLong()) fail("invalid_response")
        return seconds.asLong()
    }
    override val scope: String? get() = optionalText("scope")
    override val accessToken: String get() = record.text("access_token")
    override val refreshToken: String get() = record.text("refresh_token")
    override val idToken: String? get() = optionalText("id_token")
    override val earliestRefreshAt: Instant? get() {
        if (!record.hasNonNull("earliest_refresh_at")) return null
        val earliest = record.path("earliest_refresh_at")
        return try {
            when {
                earliest.isString -> Instant.parse(earliest.asString())
                earliest.isIntegralNumber && earliest.canConvertToLong() && earliest.asLong() >= 0 ->
                    Instant.ofEpochSecond(earliest.asLong())
                else -> fail("invalid_response")
            }
        } catch (_: Exception) { fail("invalid_response") }
    }

    private fun optionalText(name: String): String? = if (record.hasNonNull(name)) record.text(name) else null
}
