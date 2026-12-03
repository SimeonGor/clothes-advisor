package ru.itmo.clothesadvisor.notification.application.port

import ru.itmo.clothesadvisor.notification.domain.NewNotification
import ru.itmo.clothesadvisor.notification.domain.NotificationPage

internal interface Notifications {
    suspend fun save(notification: NewNotification)
    suspend fun page(recipient: Long, offset: Long, size: Int): NotificationPage
    suspend fun unread(recipient: Long): Long
    suspend fun markRead(recipient: Long, id: Long): Boolean
}
