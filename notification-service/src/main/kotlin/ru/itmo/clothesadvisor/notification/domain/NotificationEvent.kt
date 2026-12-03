package ru.itmo.clothesadvisor.notification.domain

import java.time.Instant
import java.util.UUID

internal data class NotificationEvent(
    val id: UUID,
    val occurredAt: Instant,
    val owner: Long,
    val action: NotificationAction,
)

internal sealed interface NotificationAction {
    data class AccessGranted(val stylist: Long) : NotificationAction
    data class AccessRevoked(val stylist: Long) : NotificationAction
    data class RequestCreated(val stylist: Long, val request: Long) : NotificationAction
    data class RequestCancelled(val stylist: Long, val request: Long) : NotificationAction
    data class RequestAnswered(val request: Long) : NotificationAction
    data class OutfitCreated(val outfit: Long) : NotificationAction
    data class RatingChanged(val outfit: Long) : NotificationAction
    data class RatingWithdrawn(val outfit: Long) : NotificationAction
    data class JobFinalized(val request: UUID, val outcome: JobOutcome) : NotificationAction
}

internal enum class JobOutcome { SUCCEEDED, FAILED, UNKNOWN }
