package ru.itmo.clothesadvisor.observability

import org.apache.kafka.common.errors.TimeoutException
import org.apache.kafka.common.protocol.Errors

// Kept separate so non-Kafka consumers of observability do not need kafka-clients at runtime.
object KafkaFailureDiagnostics {
    fun describe(failure: Throwable, expectedTopic: String? = null): String = FailureDiagnostics.describe(failure) reason@{ cause ->
        if (cause is TimeoutException && expectedTopic != null) {
            val pattern = Regex("Topic ${Regex.escape(expectedTopic)} not present in metadata after [0-9]{1,12} ms\\.")
            cause.message?.takeIf { pattern.matches(it) }?.let { return@reason it }
        }
        Errors.forException(cause).takeUnless { it == Errors.UNKNOWN_SERVER_ERROR }?.message()
    }
}
