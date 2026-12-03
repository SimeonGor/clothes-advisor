package ru.itmo.clothesadvisor.accountservice.adapter.http.access

import kotlinx.coroutines.reactor.mono
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.accountservice.application.ManageAccess
import ru.itmo.clothesadvisor.accountservice.adapter.observability.accessMono

@Service
internal class AccessGrantService(private val access: ManageAccess) {
    fun grant(ownerId: Long, stylistId: Long) = accessMono { access.grant(ownerId, stylistId) }
    fun revoke(ownerId: Long, stylistId: Long) = accessMono { access.revoke(ownerId, stylistId) }
    fun listRecipients(ownerId: Long, page: PageRequest) = mono {
        access.recipients(ownerId, page.pageSize, page.offset.toInt()).map { AccessRecipientResponse(it.id, it.login) }
    }
    fun listClients(stylistId: Long, page: PageRequest) = mono {
        access.clients(stylistId, page.pageSize, page.offset.toInt()).map { StylistClientResponse(it.id, it.login) }
    }
}
