package ru.itmo.clothesadvisor.notification.application

import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.itmo.clothesadvisor.notification.application.port.AccountBlocked
import ru.itmo.clothesadvisor.notification.application.port.Accounts
import ru.itmo.clothesadvisor.notification.application.port.Notifications
import ru.itmo.clothesadvisor.notification.domain.JobOutcome
import ru.itmo.clothesadvisor.notification.domain.NotificationAction
import ru.itmo.clothesadvisor.notification.domain.NotificationEvent
import ru.itmo.clothesadvisor.notification.domain.NewNotification
import ru.itmo.clothesadvisor.notification.domain.NotificationPage
import ru.itmo.clothesadvisor.notification.domain.NotificationResource

class NotificationUseCaseTests {
    @Test
    fun `given typed events when delivered then recipients texts and resources preserve the contract`() = runBlocking<Unit> {
        // given
        val source = UUID.randomUUID()
        val job = UUID.randomUUID()
        val at = Instant.parse("2026-01-01T00:00:00Z")
        val notifications = TestNotifications()
        val delivery = DeliverNotification(notifications)
        data class Case(val action: NotificationAction, val recipient: Long, val type: String,
            val message: String, val resource: NotificationResource?)
        val cases = listOf(
            Case(NotificationAction.AccessGranted(23), 23, "AccessGranted", "Вам предоставили доступ к гардеробу.",
                NotificationResource("CLIENT", "17")),
            Case(NotificationAction.AccessRevoked(23), 23, "AccessRevoked", "Доступ к гардеробу отозван.", null),
            Case(NotificationAction.RequestCreated(23, 7), 23, "StylistRequestCreated", "Получен запрос на подбор образа.",
                NotificationResource("CLIENT_REQUEST", "17/7")),
            Case(NotificationAction.RequestCancelled(23, 7), 23, "StylistRequestCancelled", "Запрос на подбор образа отменён.",
                NotificationResource("CLIENT_REQUEST", "17/7")),
            Case(NotificationAction.RequestAnswered(7), 17, "StylistRequestAnswered", "Стилист ответил на ваш запрос.",
                NotificationResource("STYLIST_REQUEST", "7")),
            Case(NotificationAction.OutfitCreated(31), 17, "StylistOutfitCreated", "Стилист добавил образ.",
                NotificationResource("OUTFIT", "31")),
            Case(NotificationAction.RatingChanged(31), 17, "OutfitRatingChanged", "У вашего образа изменилась оценка.",
                NotificationResource("OUTFIT", "31")),
            Case(NotificationAction.RatingWithdrawn(31), 17, "OutfitRatingWithdrawn", "Оценка вашего образа отозвана.",
                NotificationResource("OUTFIT", "31")),
            Case(NotificationAction.JobFinalized(job, JobOutcome.SUCCEEDED), 17, "AiJobFinalized", "AI-подбор завершён.",
                NotificationResource("AI_JOB", job.toString())),
            Case(NotificationAction.JobFinalized(job, JobOutcome.FAILED), 17, "AiJobFinalized", "AI-подбор не удался.",
                NotificationResource("AI_JOB", job.toString())),
            Case(NotificationAction.JobFinalized(job, JobOutcome.UNKNOWN), 17, "AiJobFinalized", "Результат AI-подбора неизвестен.",
                NotificationResource("AI_JOB", job.toString())),
        )
        // when
        cases.forEach { delivery.deliver(NotificationEvent(source, at, 17, it.action)) }
        // then
        assertThat(notifications.saved).containsExactlyElementsOf(cases.map {
            NewNotification(source, it.recipient, it.type, it.message, it.resource, at)
        })
    }

    @Test
    fun `given active account when operating on inbox then only its recipient is passed to persistence`() = runBlocking<Unit> {
        // given
        val calls = mutableListOf<String>()
        val account = object : Accounts {
            override suspend fun requireActive(subject: Long): Long {
                calls += "active:$subject"
                return subject
            }
        }
        val notifications = object : TestNotifications() {
            override suspend fun page(recipient: Long, offset: Long, size: Int): NotificationPage {
                calls += "page:$recipient:$offset:$size"
                return NotificationPage(4, emptyList())
            }
            override suspend fun unread(recipient: Long): Long {
                calls += "unread:$recipient"
                return 3
            }
            override suspend fun markRead(recipient: Long, id: Long): Boolean {
                calls += "read:$recipient:$id"
                return true
            }
        }
        val inbox = NotificationInbox(notifications, account)
        // when
        val page = inbox.list(17, Int.MAX_VALUE, 50)
        val unread = inbox.unread(17)
        inbox.markRead(17, 7)
        // then
        assertThat(page).isEqualTo(NotificationPage(4, emptyList()))
        assertThat(unread).isEqualTo(3)
        assertThat(calls).containsExactly("active:17", "page:17:107374182350:50", "active:17", "unread:17", "active:17", "read:17:7")
    }

    @Test
    fun `given invalid pagination when listing then account is not consulted`() {
        // given
        val inbox = NotificationInbox(TestNotifications(), object : Accounts {
            override suspend fun requireActive(subject: Long): Long = error("must not access account")
        })
        // when then
        for ((page, size) in listOf(-1 to 50, 0 to 0, 0 to 51)) {
            assertThatThrownBy { runBlocking { inbox.list(17, page, size) } }.isInstanceOf(InvalidNotificationPage::class.java)
        }
    }

    @Test
    fun `given blocked account when accessing inbox then no notification storage is called`() {
        // given
        val blocked = AccountBlocked()
        val inbox = NotificationInbox(TestNotifications(), object : Accounts {
            override suspend fun requireActive(subject: Long): Long = throw blocked
        })
        // when then
        assertThatThrownBy { runBlocking { inbox.list(17, 0, 50) } }.isSameAs(blocked)
        assertThatThrownBy { runBlocking { inbox.unread(17) } }.isSameAs(blocked)
        assertThatThrownBy { runBlocking { inbox.markRead(17, 1) } }.isSameAs(blocked)
    }

    @Test
    fun `given absent notification when marking read then use case reports not found`() {
        // given
        val inbox = NotificationInbox(object : TestNotifications() {
            override suspend fun markRead(recipient: Long, id: Long) = false
        }, object : Accounts {
            override suspend fun requireActive(subject: Long) = subject
        })
        // when then
        assertThatThrownBy { runBlocking { inbox.markRead(17, 7) } }.isInstanceOf(NotificationNotFound::class.java)
    }

    @Test
    fun `given cancelled account request when reading inbox then cancellation propagates unchanged`() {
        // given
        val cancelled = CancellationException("cancelled")
        val inbox = NotificationInbox(TestNotifications(), object : Accounts {
            override suspend fun requireActive(subject: Long): Long = throw cancelled
        })
        // when then
        assertThatThrownBy { runBlocking { inbox.unread(17) } }.isSameAs(cancelled)
    }
}

internal open class TestNotifications : Notifications {
    val saved = mutableListOf<NewNotification>()
    override suspend fun save(notification: NewNotification) { saved += notification }
    override suspend fun page(recipient: Long, offset: Long, size: Int): NotificationPage = error("unexpected page access")
    override suspend fun unread(recipient: Long): Long = error("unexpected unread access")
    override suspend fun markRead(recipient: Long, id: Long): Boolean = error("unexpected mark read")
}
