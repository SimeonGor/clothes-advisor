package ru.itmo.clothesadvisor.recommendationservice.adapter.messaging

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.r2dbc.spi.Row
import io.r2dbc.spi.RowMetadata
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.function.BiFunction
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.errors.TimeoutException
import org.apache.kafka.common.errors.TopicAuthorizationException
import org.apache.kafka.common.protocol.Errors
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.slf4j.LoggerFactory
import org.springframework.kafka.core.KafkaProducerException
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.r2dbc.core.RowsFetchSpec
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.observability.KafkaFailureDiagnostics
import ru.itmo.clothesadvisor.recommendationservice.config.KafkaDeliveryConfiguration

class ExecutionOutboxRelayLoggingTests {
    private val topic = "ai-selection.execution-events"
    private val secret = "Bearer secret-token https://photos/private?signature=secret data:image/jpeg;base64,private prompt"

    @Test
    fun `wrapped broker timeout logs safe detail and retry context without acknowledging`() {
        // given
        val id = UUID.randomUUID()
        val database = mock(DatabaseClient::class.java)
        val sql = mock(DatabaseClient.GenericExecuteSpec::class.java)
        val row = mock(Row::class.java)
        `when`(row.get("event_id", UUID::class.java)).thenReturn(id)
        `when`(row.get("type", String::class.java)).thenReturn("RecommendationStarted")
        `when`(row.get("aggregate_id", String::class.java)).thenReturn(UUID.randomUUID().toString())
        `when`(row.get("attempts", Int::class.javaObjectType)).thenReturn(3)
        `when`(row.get("request_month", String::class.java)).thenReturn("2026-11-01")
        `when`(row.get("envelope", String::class.java)).thenReturn(secret)
        `when`(database.sql(anyString())).thenReturn(sql)
        doAnswer { invocation ->
            val mapper = invocation.getArgument<BiFunction<Row, RowMetadata, Any>>(0)
            val event = mapper.apply(row, mock(RowMetadata::class.java))
            @Suppress("UNCHECKED_CAST")
            val fetch = mock(RowsFetchSpec::class.java) as RowsFetchSpec<Any>
            `when`(fetch.one()).thenReturn(Mono.just(event))
            fetch
        }.`when`(sql).map(any<BiFunction<Row, RowMetadata, Any>>())
        @Suppress("UNCHECKED_CAST")
        val kafka = mock(KafkaTemplate::class.java) as KafkaTemplate<String, String>
        val reason = "Topic $topic not present in metadata after 60000 ms."
        val failure = KafkaProducerException(ProducerRecord(topic, secret, secret), secret, TimeoutException(reason))
        `when`(kafka.send(any<ProducerRecord<String, String>>())).thenReturn(CompletableFuture.failedFuture(failure))
        val logger = LoggerFactory.getLogger(ExecutionOutboxRelay::class.java) as Logger
        val logs = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(logs)
        try {
            // when
            ExecutionOutboxRelay(database, kafka).publishNext()

            // then
            val event = logs.list.single()
            assertThat(event.formattedMessage).contains(id.toString(), "attempt=3", "retry after lease expires (60s)", reason,
                "ExecutionException -> KafkaProducerException -> TimeoutException")
            assertThat(event.formattedMessage).doesNotContain(secret, "Bearer", "https://", "base64", "prompt")
            assertThat(event.throwableProxy).isNull()
            verify(database, times(1)).sql(anyString())

            // given: reuse the claimed row to exercise both controlled validation failures.
            `when`(row.get("request_month", String::class.java)).thenReturn(null)
            for ((type, expectedReason) in listOf(
                secret to "Unsupported execution event type",
                "RecommendationStarted" to "Execution event requestMonth is missing",
            )) {
                `when`(row.get("type", String::class.java)).thenReturn(type)
                logs.list.clear()
                // when
                ExecutionOutboxRelay(database, kafka).publishNext()
                // then
                assertThat(logs.list.single().formattedMessage).contains("topic=$topic", expectedReason).doesNotContain(secret)
            }
            verify(kafka, times(1)).send(any<ProducerRecord<String, String>>())
            verify(database, times(3)).sql(anyString())
        } finally {
            logger.detachAppender(logs)
        }
    }

    @Test
    fun `broker details use canonical reasons unless the exact expected topic timeout is recognized`() {
        // given
        val cases = listOf(
            TimeoutException(secret) to Errors.REQUEST_TIMED_OUT.message(),
            TimeoutException("Topic $topic not present in metadata after 60000 ms. $secret") to Errors.REQUEST_TIMED_OUT.message(),
            TimeoutException("Topic $secret not present in metadata after 60000 ms.") to Errors.REQUEST_TIMED_OUT.message(),
            TimeoutException("Topic other-topic not present in metadata after 60000 ms.") to Errors.REQUEST_TIMED_OUT.message(),
            TopicAuthorizationException(secret) to Errors.TOPIC_AUTHORIZATION_FAILED.message(),
            IllegalStateException(secret) to "exception message withheld",
        )
        for ((cause, reason) in cases) {
            val failure = ExecutionException(secret, KafkaProducerException(ProducerRecord(topic, secret, secret), secret, cause))

            // when
            val diagnostic = KafkaFailureDiagnostics.describe(failure, topic)

            // then
            assertThat(diagnostic).contains(reason, cause.javaClass.simpleName)
                .doesNotContain(secret, "Bearer", "https://", "base64", "prompt", "other-topic")
        }
    }

    @Test
    fun `producer callback leaves safe diagnostic ownership to relay`() {
        // given
        val root = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        val logs = ListAppender<ILoggingEvent>().apply { start() }
        root.addAppender(logs)
        try {
            // when
            KafkaDeliveryConfiguration().producerListener().onError(
                ProducerRecord<Any, Any>(topic, secret, secret), null, IllegalStateException(secret),
            )

            // then
            assertThat(logs.list).isEmpty()
        } finally {
            root.detachAppender(logs)
        }
    }
}
