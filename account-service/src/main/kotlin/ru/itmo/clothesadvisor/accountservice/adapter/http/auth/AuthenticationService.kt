package ru.itmo.clothesadvisor.accountservice.adapter.http.auth

import java.time.Instant
import kotlinx.coroutines.reactor.mono
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Service
import org.springframework.transaction.TransactionException
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.accountservice.application.Authentication
import ru.itmo.clothesadvisor.accountservice.config.AccountAuthenticationUnavailableException

@Service
internal class AuthenticationService(private val authentication: Authentication) {
    fun login(login: String, password: String) = mono { authentication.login(login, password).toResponse() }.sanitize()
    fun refresh(token: String?) = mono { authentication.refresh(token).toResponse() }.sanitize()
    fun logout(token: String?): Mono<Void> = mono { authentication.logout(token) }.then().sanitize()
    fun currentAccount(userId: Long) = mono {
        authentication.currentAccount(userId).let { CurrentAccountResponse(it.id, it.login, it.role) }
    }.onErrorMap(DataAccessException::class.java) { AccountAuthenticationUnavailableException() }

    fun principal(userId: Long) = mono { authentication.principal(userId) }
        .onErrorMap(DataAccessException::class.java) { AccountAuthenticationUnavailableException() }

    private fun <T : Any> Mono<T>.sanitize(): Mono<T> = onErrorMap(
        { it is DataAccessException || it is TransactionException },
        { AccountAuthenticationUnavailableException() },
    )

    private fun ru.itmo.clothesadvisor.accountservice.application.SessionAuthentication.toResponse() =
        SessionAuthentication(LoginResponse(accessToken.value, accessToken.expiresIn), refreshToken, expiresAt)
}

internal class SessionAuthentication(val response: LoginResponse, val refreshToken: String, val expiresAt: Instant)
