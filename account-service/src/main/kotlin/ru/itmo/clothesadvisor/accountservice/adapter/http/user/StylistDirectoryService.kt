package ru.itmo.clothesadvisor.accountservice.adapter.http.user

import kotlinx.coroutines.reactor.mono
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.accountservice.application.port.Accounts
import ru.itmo.clothesadvisor.accountservice.adapter.http.access.AccessRecipientResponse

@Service
internal class StylistDirectoryService(private val accounts: Accounts) {
    fun list(pageable: Pageable) = mono { accounts.activeStylists(pageable.pageSize, pageable.offset.toInt()) }
        .flatMapIterable { it }.map { AccessRecipientResponse(it.id, it.login) }
}
