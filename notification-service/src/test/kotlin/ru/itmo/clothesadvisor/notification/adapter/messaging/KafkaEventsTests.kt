package ru.itmo.clothesadvisor.notification.adapter.messaging

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.itmo.clothesadvisor.notification.application.DeliverNotification
import ru.itmo.clothesadvisor.notification.application.TestNotifications
import ru.itmo.clothesadvisor.notification.domain.NewNotification

class KafkaEventsTests {
    @Test
    fun `given pending save when consuming then listener returns only after persistence completes`() {
        // given
        val started = CountDownLatch(1)
        val committed = CompletableDeferred<Unit>()
        val notifications = object : TestNotifications() {
            override suspend fun save(notification: NewNotification) {
                started.countDown()
                committed.await()
                super.save(notification)
            }
        }
        val listener = KafkaEvents(DomainEvents(), DeliverNotification(notifications), unexpectedRejection())
        Executors.newSingleThreadExecutor().use { executor ->
            // when
            val consumed = executor.submit { listener.consume(valid()) }
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue()
                // then
                assertThat(consumed.isDone).isFalse()
            } finally {
                committed.complete(Unit)
            }
            consumed.get(5, TimeUnit.SECONDS)
            assertThat(notifications.saved).hasSize(1)
        }
    }

    @Test
    fun `given pending quarantine when consuming invalid record then listener waits for durable rejection`() {
        // given
        val started = CountDownLatch(1)
        val committed = CompletableDeferred<Unit>()
        var stored: List<Any>? = null
        val rejected = object : RejectedEvents {
            override suspend fun reject(topic: String, partition: Int, offset: Long, reason: RejectionReason) {
                started.countDown()
                committed.await()
                stored = listOf(topic, partition, offset, reason)
            }
        }
        val notifications = TestNotifications()
        val listener = KafkaEvents(DomainEvents(), DeliverNotification(notifications), rejected)
        Executors.newSingleThreadExecutor().use { executor ->
            // when
            val consumed = executor.submit { listener.consume(invalid()) }
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue()
                // then
                assertThat(consumed.isDone).isFalse()
            } finally {
                committed.complete(Unit)
            }
            consumed.get(5, TimeUnit.SECONDS)
            assertThat(stored).containsExactly(ACCESS, 2, 42L, RejectionReason.UNSUPPORTED_VERSION)
            assertThat(notifications.saved).isEmpty()
        }
    }

    @Test
    fun `given failed or cancelled save when consuming then failure escapes without quarantine`() {
        for (failure in listOf(IllegalStateException("save failed"), CancellationException("cancelled"))) {
            // given
            val listener = KafkaEvents(DomainEvents(), DeliverNotification(object : TestNotifications() {
                override suspend fun save(notification: NewNotification) { throw failure }
            }), unexpectedRejection())
            // when then
            assertThatThrownBy { listener.consume(valid()) }.isInstanceOf(failure.javaClass).hasMessage(failure.message)
        }
    }

    @Test
    fun `given failed quarantine when consuming invalid record then failure escapes for redelivery`() {
        // given
        val failure = IllegalStateException("quarantine failed")
        val listener = KafkaEvents(DomainEvents(), DeliverNotification(TestNotifications()), object : RejectedEvents {
            override suspend fun reject(topic: String, partition: Int, offset: Long, reason: RejectionReason) { throw failure }
        })
        // when then
        assertThatThrownBy { listener.consume(invalid()) }.isInstanceOf(failure.javaClass).hasMessage(failure.message)
    }

    private fun unexpectedRejection() = object : RejectedEvents {
        override suspend fun reject(topic: String, partition: Int, offset: Long, reason: RejectionReason) {
            error("valid delivery must not be quarantined")
        }
    }

    private fun valid() = ConsumerRecord(ACCESS, 2, 42L, byteArrayOf(), """{
        "eventId":"00112233-4455-6677-8899-aabbccddeeff","eventType":"AccessGranted","schemaVersion":1,
        "occurredAt":"2026-01-01T00:00:00Z","aggregateId":"42","payload":{"ownerId":17,"stylistId":23}}
    """.toByteArray())

    private fun invalid() = ConsumerRecord(ACCESS, 2, 42L, byteArrayOf(), """{"schemaVersion":2}""".toByteArray())
}
