package ru.itmo.clothesadvisor.notification.domain

import java.time.Instant
import java.util.UUID

internal data class NotificationResource(val type: String, val id: String)
internal data class Notification(
    val id: Long,
    val type: String,
    val message: String,
    val resource: NotificationResource?,
    val createdAt: Instant,
    val readAt: Instant?,
)
internal data class NewNotification(
    val sourceEvent: UUID,
    val recipient: Long,
    val type: String,
    val message: String,
    val resource: NotificationResource?,
    val createdAt: Instant,
)
internal data class NotificationPage(val total: Long, val items: List<Notification>)
