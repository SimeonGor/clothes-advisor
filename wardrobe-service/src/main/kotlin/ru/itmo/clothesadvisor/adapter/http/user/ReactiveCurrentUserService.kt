package ru.itmo.clothesadvisor.adapter.http.user

import ru.itmo.clothesadvisor.adapter.account.toActiveCurrentUser

import org.springframework.stereotype.Service
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.adapter.account.AccountClient
import ru.itmo.clothesadvisor.domain.access.AccountUnavailableException

@Service
internal class ReactiveCurrentUserService(private val accounts: AccountClient) {
    fun requireActive(id: Long): Mono<CurrentUser> =
        accounts.getUser(id)
            .switchIfEmpty(Mono.error(AccountUnavailableException()))
            .map { it.toActiveCurrentUser(id) }
}
