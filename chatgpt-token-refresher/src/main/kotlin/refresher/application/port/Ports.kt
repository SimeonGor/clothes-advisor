package refresher.application.port

import java.time.Instant
import refresher.domain.Credentials
import refresher.domain.Login
import refresher.domain.RefreshResponse
import refresher.domain.RefreshState

internal interface CredentialStore {
    fun <T> locked(action: () -> T): T
    fun loadLogin(): Login?
    fun readState(): RefreshState?
    fun writeState(state: RefreshState)
    fun save(credentials: Credentials)
    fun deleteState()
}

internal interface AccessProjection {
    fun publish(credentials: Credentials)
    fun clear()
}

internal interface TokenProvider {
    fun refresh(credentials: Credentials): RefreshResponse
    fun verify(idToken: String, previous: Credentials, received: Instant)
}
