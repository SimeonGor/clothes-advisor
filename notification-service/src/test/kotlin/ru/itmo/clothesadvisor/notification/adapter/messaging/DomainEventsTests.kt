package ru.itmo.clothesadvisor.notification.adapter.messaging

import java.time.Instant
import java.util.UUID
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.itmo.clothesadvisor.notification.domain.NotificationAction

class DomainEventsTests {
    private val events = DomainEvents()
    private val id = UUID.fromString("00112233-4455-6677-8899-aabbccddeeff")

    @Test
    fun `given valid wire event when decoded then typed event contains only required fields`() {
        // given
        val body = envelope("AccessGranted", """"stylistId":23,"privateNotes":"secret"""")
        // when
        val event = events.decode(ACCESS, body.toByteArray())
        // then
        assertThat(event.id).isEqualTo(id)
        assertThat(event.owner).isEqualTo(17)
        assertThat(event.occurredAt).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"))
        assertThat(event.action).isEqualTo(NotificationAction.AccessGranted(23))
        assertThat(event.toString()).doesNotContain("secret", "privateNotes")
    }

    @Test
    fun `given malformed ambiguous or misrouted wire events when decoded then records are rejected`() {
        // given
        val valid = envelope("AccessGranted", """"stylistId":23""")
        val bodies = listOf(null, "{", "{}", "$valid {}",
            valid.replace("\"ownerId\":17", "\"ownerId\":17,\"ownerId\":23"),
            valid.replace("\"stylistId\":23", "\"stylistId\":\"23\""),
            valid.replace("\"ownerId\":17", "\"ownerId\":0"),
            valid.replace("\"ownerId\":17", "\"ownerId\":9223372036854775808"),
            valid.replace(id.toString(), "1-1-1-1-1"),
            valid.replace("2026-01-01T00:00:00Z", "+294276-12-31T23:59:59.999999500Z"),
            valid.replace("2026-01-01T00:00:00Z", "-4713-12-31T23:59:59.999999999Z"),
            envelope("StylistRequestAnswered", """"requestId":7"""))
        // when then
        bodies.forEach { body ->
            assertThatThrownBy { events.decode(ACCESS, body?.toByteArray()) }
                .isInstanceOfSatisfying(InvalidDomainEvent::class.java) {
                    assertThat(it.reason).isEqualTo(RejectionReason.INVALID_EVENT)
                }
        }
    }

    @Test
    fun `given unsupported schema when decoded then version rejection takes precedence over payload`() {
        // given when then
        assertThatThrownBy { events.decode(ACCESS, """{"schemaVersion":2}""".toByteArray()) }
            .isInstanceOfSatisfying(InvalidDomainEvent::class.java) {
                assertThat(it.reason).isEqualTo(RejectionReason.UNSUPPORTED_VERSION)
            }
    }

    @Test
    fun `given invalid job outcome or month when decoded then record is rejected`() {
        // given when then
        for ((month, outcome) in listOf("2026-01-02" to "SUCCEEDED", "invalid" to "FAILED", "2026-01-01" to "INVALID")) {
            val body = envelope("AiJobFinalized", """"requestId":"$id","requestMonth":"$month","applicationOutcome":"$outcome"""")
            assertThatThrownBy { events.decode(JOBS, body.toByteArray()) }.isInstanceOf(InvalidDomainEvent::class.java)
        }
    }

    private fun envelope(type: String, payload: String) = """{"eventId":"$id","eventType":"$type","schemaVersion":1,
        "occurredAt":"2026-01-01T00:00:00Z","aggregateId":"42","payload":{"ownerId":17,$payload}}"""
}
