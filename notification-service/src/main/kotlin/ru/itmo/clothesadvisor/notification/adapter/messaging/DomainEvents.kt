package ru.itmo.clothesadvisor.notification.adapter.messaging

import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID
import org.springframework.stereotype.Component
import ru.itmo.clothesadvisor.notification.domain.JobOutcome
import ru.itmo.clothesadvisor.notification.domain.NotificationAction
import ru.itmo.clothesadvisor.notification.domain.NotificationEvent
import tools.jackson.core.JacksonException
import tools.jackson.core.StreamReadFeature
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

internal const val ACCESS = "stylist-access.events"
internal const val REQUESTS = "stylist-requests.events"
internal const val OUTFITS = "stylist-outfits.events"
internal const val RATINGS = "outfit-ratings.events"
internal const val JOBS = "ai-jobs.events"

// R2DBC maps earlier instants to -infinity and rounds to the nearest microsecond.
private val firstFiniteTimestamp = Instant.parse("-4712-01-01T00:00:00Z")
private val firstTimestampRoundingPastPostgresRange = Instant.parse("+294277-01-01T00:00:00Z").minusNanos(500)

internal enum class RejectionReason { INVALID_EVENT, UNSUPPORTED_VERSION }

internal class InvalidDomainEvent(val reason: RejectionReason = RejectionReason.INVALID_EVENT) : RuntimeException()

@Component
internal class DomainEvents {
    private val json = JsonMapper.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .build()

    fun decode(topic: String, body: ByteArray?): NotificationEvent {
        try {
            val event = json.readTree(body ?: throw InvalidDomainEvent())
            if (event.id("schemaVersion") != 1L) throw InvalidDomainEvent(RejectionReason.UNSUPPORTED_VERSION)
            val eventId = uuid(event.text("eventId"))
            val type = event.text("eventType")
            event.text("aggregateId")
            val occurredAt = Instant.parse(event.text("occurredAt"))
            if (occurredAt < firstFiniteTimestamp || occurredAt >= firstTimestampRoundingPastPostgresRange) {
                throw InvalidDomainEvent()
            }
            val payload = event.path("payload")
            val owner = payload.id("ownerId")
            val action = when (topic) {
                ACCESS -> {
                    val stylist = payload.id("stylistId")
                    when (type) {
                        "AccessGranted" -> NotificationAction.AccessGranted(stylist)
                        "AccessRevoked" -> NotificationAction.AccessRevoked(stylist)
                        else -> throw InvalidDomainEvent()
                    }
                }
                REQUESTS -> {
                    val requestId = payload.id("requestId")
                    when (type) {
                        "StylistRequestCreated" -> NotificationAction.RequestCreated(payload.id("stylistId"), requestId)
                        "StylistRequestCancelled" -> NotificationAction.RequestCancelled(payload.id("stylistId"), requestId)
                        "StylistRequestAnswered" -> NotificationAction.RequestAnswered(requestId)
                        else -> throw InvalidDomainEvent()
                    }
                }
                OUTFITS, RATINGS -> {
                    when (topic to type) {
                        OUTFITS to "StylistOutfitCreated" -> NotificationAction.OutfitCreated(payload.id("outfitId"))
                        RATINGS to "OutfitRatingChanged" -> NotificationAction.RatingChanged(payload.id("outfitId"))
                        RATINGS to "OutfitRatingWithdrawn" -> NotificationAction.RatingWithdrawn(payload.id("outfitId"))
                        else -> throw InvalidDomainEvent()
                    }
                }
                JOBS -> {
                    if (type != "AiJobFinalized" || LocalDate.parse(payload.text("requestMonth")).dayOfMonth != 1) {
                        throw InvalidDomainEvent()
                    }
                    val outcome = when (payload.text("applicationOutcome")) {
                        "SUCCEEDED" -> JobOutcome.SUCCEEDED
                        "FAILED" -> JobOutcome.FAILED
                        "UNKNOWN" -> JobOutcome.UNKNOWN
                        else -> throw InvalidDomainEvent()
                    }
                    NotificationAction.JobFinalized(uuid(payload.text("requestId")), outcome)
                }
                else -> throw InvalidDomainEvent()
            }
            return NotificationEvent(eventId, occurredAt, owner, action)
        } catch (_: JacksonException) {
            throw InvalidDomainEvent()
        } catch (_: DateTimeParseException) {
            throw InvalidDomainEvent()
        }
    }

    private fun JsonNode.text(key: String): String = path(key).takeIf { it.isString }?.stringValue()
        ?.takeIf { it.isNotBlank() } ?: throw InvalidDomainEvent()

    private fun JsonNode.id(key: String): Long = path(key)
        .takeIf { it.isIntegralNumber && it.canConvertToLong() }?.longValue()
        ?.takeIf { it > 0 } ?: throw InvalidDomainEvent()

    private fun uuid(value: String): UUID {
        val id = try { UUID.fromString(value) } catch (_: IllegalArgumentException) { throw InvalidDomainEvent() }
        if (!id.toString().equals(value, ignoreCase = true)) throw InvalidDomainEvent()
        return id
    }
}
