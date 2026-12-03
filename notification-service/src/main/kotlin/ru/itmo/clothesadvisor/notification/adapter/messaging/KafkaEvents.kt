package ru.itmo.clothesadvisor.notification.adapter.messaging

import io.micrometer.tracing.Span
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import ru.itmo.clothesadvisor.observability.DurableTrace
import ru.itmo.clothesadvisor.notification.application.DeliverNotification

// Rejection coordinates are a transport concern, separate from the application persistence port.
internal interface RejectedEvents {
    suspend fun reject(topic: String, partition: Int, offset: Long, reason: RejectionReason)
}

@Component
internal class KafkaEvents(
    private val events: DomainEvents, private val delivery: DeliverNotification,
    private val rejected: RejectedEvents,
    private val trace: DurableTrace = DurableTrace.disabled,
) {
    @KafkaListener(topics = [ACCESS, REQUESTS, OUTFITS, RATINGS, JOBS])
    fun consume(record: ConsumerRecord<ByteArray, ByteArray>) {
        val event = try {
            events.decode(record.topic(), record.value())
        } catch (error: InvalidDomainEvent) {
            runBlocking {
                withTimeout(30_000) { rejected.reject(record.topic(), record.partition(), record.offset(), error.reason) }
            }
            return
        }
        // This is a dedicated Kafka listener thread. Returning acknowledges the record.
        val parent = DurableTrace.header(record.headers().lastHeader(DurableTrace.HEADER)?.value())
        trace.child(parent, "${record.topic()} notify", Span.Kind.CONSUMER) {
            runBlocking { withTimeout(30_000) { delivery.deliver(event) } }
        }
    }
}
