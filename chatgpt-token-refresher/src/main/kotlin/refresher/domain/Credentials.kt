package refresher.domain

import java.time.Instant

internal const val ISSUER = "https://auth.openai.com"
internal val requiredScopes = setOf("resource.invoke", "chatgpt.tokens.use.direct")

// Secret-bearing models deliberately retain Object.toString().
internal class Credentials(
    val clientId: String,
    val issuer: String,
    val subject: String,
    val accessToken: String,
    val refreshToken: String,
    val idToken: String,
    val scopes: List<String>,
    val expiresAt: String,
    val earliestRefreshAt: RecordTime = RecordTime.Absent,
)

// A malformed optional timestamp is checked only after journal recovery, as before.
internal sealed interface RecordTime {
    data object Absent : RecordTime
    data object Invalid : RecordTime
    class Text(val value: String) : RecordTime
}

internal class Login(val registeredClientId: String, val credentials: Credentials, val generation: String)

internal class RefreshState(
    val generation: String,
    val phase: String?,
    val receivedAt: String? = null,
    val response: RefreshResponse? = null,
)

// The transport retains the complete response, including extensions, for durable recovery.
// Fields are decoded on access, after checkpointing, not when the response is received.
internal interface RefreshResponse {
    val tokenType: String
    val expiresIn: Long
    val scope: String?
    val accessToken: String
    val refreshToken: String
    val idToken: String?
    val earliestRefreshAt: Instant?
}

// No provider body, token, identifying path or nested exception reaches diagnostics.
internal class Failure(val category: String) : RuntimeException(category, null, false, false)
internal fun fail(category: String): Nothing = throw Failure(category)
