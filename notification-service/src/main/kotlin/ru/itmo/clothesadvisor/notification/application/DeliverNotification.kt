package ru.itmo.clothesadvisor.notification.application

import ru.itmo.clothesadvisor.notification.domain.NewNotification
import ru.itmo.clothesadvisor.notification.domain.NotificationResource
import ru.itmo.clothesadvisor.notification.application.port.Notifications
import ru.itmo.clothesadvisor.notification.domain.JobOutcome
import ru.itmo.clothesadvisor.notification.domain.NotificationAction
import ru.itmo.clothesadvisor.notification.domain.NotificationEvent

internal class DeliverNotification(private val notifications: Notifications) {
    suspend fun deliver(event: NotificationEvent) {
        fun notification(type: String, recipient: Long, message: String, resource: NotificationResource?) =
            NewNotification(event.id, recipient, type, message, resource, event.occurredAt)

        val owner = event.owner
        val notification = when (val action = event.action) {
            is NotificationAction.AccessGranted -> notification("AccessGranted", action.stylist,
                "Вам предоставили доступ к гардеробу.", NotificationResource("CLIENT", owner.toString()))
            is NotificationAction.AccessRevoked -> notification("AccessRevoked", action.stylist,
                "Доступ к гардеробу отозван.", null)
            is NotificationAction.RequestCreated -> notification("StylistRequestCreated", action.stylist,
                "Получен запрос на подбор образа.", NotificationResource("CLIENT_REQUEST", "$owner/${action.request}"))
            is NotificationAction.RequestCancelled -> notification("StylistRequestCancelled", action.stylist,
                "Запрос на подбор образа отменён.", NotificationResource("CLIENT_REQUEST", "$owner/${action.request}"))
            is NotificationAction.RequestAnswered -> notification("StylistRequestAnswered", owner,
                "Стилист ответил на ваш запрос.", NotificationResource("STYLIST_REQUEST", action.request.toString()))
            is NotificationAction.OutfitCreated -> notification("StylistOutfitCreated", owner,
                "Стилист добавил образ.", NotificationResource("OUTFIT", action.outfit.toString()))
            is NotificationAction.RatingChanged -> notification("OutfitRatingChanged", owner,
                "У вашего образа изменилась оценка.", NotificationResource("OUTFIT", action.outfit.toString()))
            is NotificationAction.RatingWithdrawn -> notification("OutfitRatingWithdrawn", owner,
                "Оценка вашего образа отозвана.", NotificationResource("OUTFIT", action.outfit.toString()))
            is NotificationAction.JobFinalized -> notification("AiJobFinalized", owner,
                when (action.outcome) {
                    JobOutcome.SUCCEEDED -> "AI-подбор завершён."
                    JobOutcome.FAILED -> "AI-подбор не удался."
                    JobOutcome.UNKNOWN -> "Результат AI-подбора неизвестен."
                }, NotificationResource("AI_JOB", action.request.toString()))
        }
        notifications.save(notification)
    }
}
