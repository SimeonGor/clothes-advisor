package ru.itmo.clothesadvisor.notification.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import ru.itmo.clothesadvisor.notification.application.DeliverNotification
import ru.itmo.clothesadvisor.notification.application.NotificationInbox
import ru.itmo.clothesadvisor.notification.application.port.Accounts
import ru.itmo.clothesadvisor.notification.application.port.Notifications

@Configuration(proxyBeanMethods = false)
internal class NotificationUseCaseConfiguration {
    @Bean
    fun notificationInbox(notifications: Notifications, accounts: Accounts) = NotificationInbox(notifications, accounts)

    @Bean
    fun deliverNotification(notifications: Notifications) = DeliverNotification(notifications)
}
