package ru.itmo.clothesadvisor.notification.adapter.http

import kotlinx.coroutines.reactor.mono
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.notification.application.InvalidNotificationPage
import ru.itmo.clothesadvisor.notification.application.NotificationInbox
import ru.itmo.clothesadvisor.notification.application.NotificationNotFound
import ru.itmo.clothesadvisor.notification.application.port.AccountBlocked
import ru.itmo.clothesadvisor.notification.application.port.AccountNotFound
import ru.itmo.clothesadvisor.notification.application.port.AccountUnavailable
import ru.itmo.clothesadvisor.notification.domain.Notification

@RestController
internal class NotificationController(private val inbox: NotificationInbox) : NotificationApi {
    override fun list(jwt: Jwt, page: Int, size: Int): Mono<ResponseEntity<List<Notification>>> = mono {
        val result = inbox.list(jwt.subject!!.toLong(), page, size)
        ResponseEntity.ok().header("X-Total-Count", result.total.toString()).body(result.items)
    }.onErrorMap(::httpError)

    override fun unread(jwt: Jwt): Mono<Map<String, Long>> =
        mono { mapOf("count" to inbox.unread(jwt.subject!!.toLong())) }.onErrorMap(::httpError)

    override fun markRead(jwt: Jwt, id: Long): Mono<Void> =
        mono { inbox.markRead(jwt.subject!!.toLong(), id) }.then().onErrorMap(::httpError)

    private fun httpError(error: Throwable): Throwable {
        val status = when (error) {
            is InvalidNotificationPage -> HttpStatus.BAD_REQUEST
            is NotificationNotFound -> HttpStatus.NOT_FOUND
            is AccountNotFound -> HttpStatus.UNAUTHORIZED
            is AccountBlocked -> HttpStatus.FORBIDDEN
            is AccountUnavailable -> HttpStatus.SERVICE_UNAVAILABLE
            else -> return error
        }
        return ResponseStatusException(status)
    }
}
