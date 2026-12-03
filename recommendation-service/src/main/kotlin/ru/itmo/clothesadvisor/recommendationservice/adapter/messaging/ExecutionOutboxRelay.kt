package ru.itmo.clothesadvisor.recommendationservice.adapter.messaging

import io.micrometer.tracing.Span
import java.util.UUID
import org.apache.kafka.clients.producer.ProducerRecord
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import ru.itmo.clothesadvisor.observability.DurableTrace
import ru.itmo.clothesadvisor.observability.KafkaFailureDiagnostics

@Component
@Profile("kafka")
class ExecutionOutboxRelay(
    private val database: DatabaseClient, private val kafka: KafkaTemplate<String, String>,
    private val trace: DurableTrace = DurableTrace.disabled,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelay = 250)
    fun publishNext() {
        val event = database.sql(CLAIM).map { row, _ ->
            Event(
                row.get("event_id", UUID::class.java)!!, row.get("type", String::class.java)!!,
                row.get("aggregate_id", String::class.java)!!, row.get("attempts", Int::class.javaObjectType)!!,
                row.get("request_month", String::class.java), row.get("envelope", String::class.java)!!,
                row.get("traceparent", String::class.java),
            )
        }.one().block() ?: return
        fun logFailure(reason: String) {
            logger.warn(
                "Execution outbox send failed eventId={} topic={} attempt={}; retry after lease expires (60s); reason={}",
                event.id, TOPIC, event.attempts, reason,
            )
        }
        if (event.type != "RecommendationStarted" && event.type != "RecommendationFinished") {
            return logFailure("Unsupported execution event type")
        }
        val month = event.month ?: return logFailure("Execution event requestMonth is missing")
        try {
            val key = "$month/${event.aggregateId}"
            trace.child(event.traceparent, "$TOPIC publish", Span.Kind.PRODUCER) { parent ->
                val record = ProducerRecord(TOPIC, key, event.envelope)
                parent?.let { record.headers().add(DurableTrace.HEADER, it.toByteArray(Charsets.US_ASCII)) }
                kafka.send(record).get()
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return
        } catch (failure: Exception) {
            logFailure(KafkaFailureDiagnostics.describe(failure, TOPIC))
            return
        }
        database.sql(
            """
            UPDATE outbox_event SET published_at = clock_timestamp()
            WHERE event_id = :id AND attempts = :attempts AND published_at IS NULL
            """,
        ).bind("id", event.id).bind("attempts", event.attempts).fetch().rowsUpdated().block()
    }

    private data class Event(
        val id: UUID, val type: String, val aggregateId: String, val attempts: Int, val month: String?, val envelope: String,
        val traceparent: String?,
    )

    private companion object {
        const val TOPIC = "ai-selection.execution-events"
        const val CLAIM = """
            WITH due AS (
                SELECT event_id FROM outbox_event
                WHERE published_at IS NULL AND next_attempt_at <= clock_timestamp()
                ORDER BY next_attempt_at, created_at, event_id
                LIMIT 1 FOR UPDATE SKIP LOCKED
            )
            UPDATE outbox_event AS e
            SET attempts = attempts + 1, next_attempt_at = clock_timestamp() + interval '60 seconds'
            FROM due WHERE e.event_id = due.event_id
            RETURNING e.event_id, e.type, e.aggregate_id, e.attempts, e.payload->>'requestMonth' AS request_month,
                CASE WHEN pg_input_is_valid(e.payload->>'requestMonth', 'date') AND pg_input_is_valid(e.aggregate_id, 'uuid')
                     THEN (SELECT coalesce(r.execution_traceparent, r.traceparent) FROM recommendation_request r
                           WHERE r.request_month = (e.payload->>'requestMonth')::date AND r.request_id = e.aggregate_id::uuid)
                END AS traceparent,
                jsonb_build_object(
                    'eventId', e.event_id, 'eventType', e.type, 'schemaVersion', e.schema_version,
                    'aggregateId', e.aggregate_id,
                    'occurredAt', to_char(e.created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
                    'payload', e.payload
                )::text AS envelope
        """
    }
}
