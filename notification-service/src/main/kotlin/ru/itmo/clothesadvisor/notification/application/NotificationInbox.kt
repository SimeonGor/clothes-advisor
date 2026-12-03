package ru.itmo.clothesadvisor.notification.application

import ru.itmo.clothesadvisor.notification.domain.NotificationPage
import ru.itmo.clothesadvisor.notification.application.port.Accounts
import ru.itmo.clothesadvisor.notification.application.port.Notifications

internal class NotificationInbox(private val notifications: Notifications, private val accounts: Accounts) {
    suspend fun list(subject: Long, page: Int, size: Int): NotificationPage {
        if (page < 0 || size !in 1..50) throw InvalidNotificationPage()
        val recipient = accounts.requireActive(subject)
        return notifications.page(recipient, page.toLong() * size, size)
    }

    suspend fun unread(subject: Long): Long = notifications.unread(accounts.requireActive(subject))

    suspend fun markRead(subject: Long, id: Long) {
        val recipient = accounts.requireActive(subject)
        if (!notifications.markRead(recipient, id)) throw NotificationNotFound()
    }
}

internal class InvalidNotificationPage : RuntimeException()
internal class NotificationNotFound : RuntimeException()
