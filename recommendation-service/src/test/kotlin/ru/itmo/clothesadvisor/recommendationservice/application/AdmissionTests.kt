package ru.itmo.clothesadvisor.recommendationservice.application

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal
import ru.itmo.clothesadvisor.recommendationservice.domain.Weather
import ru.itmo.clothesadvisor.recommendationservice.domain.RecommendationCommand
import ru.itmo.clothesadvisor.recommendationservice.domain.CandidateSnapshot
import ru.itmo.clothesadvisor.recommendationservice.domain.RecommendationSnapshot
import ru.itmo.clothesadvisor.recommendationservice.domain.AdmissionDecision
import ru.itmo.clothesadvisor.recommendationservice.domain.ExistingRecommendation
import ru.itmo.clothesadvisor.recommendationservice.domain.RequestRetention
import ru.itmo.clothesadvisor.recommendationservice.application.port.AdmissionTransaction
import ru.itmo.clothesadvisor.recommendationservice.application.port.AdmissionTransactions

internal class AdmissionTests {
    private val month = LocalDate.of(2026, 12, 1)
    private val candidate = CandidateSnapshot(1, "Shirt", "TOP", "Top", "White", "Cotton",
        11, UUID.randomUUID(), "image/png", 3)
    private val command = RecommendationCommand(month, UUID.randomUUID(), 17, 1, SelectionGoal.OUTFIT,
        Instant.parse("2026-12-01T10:00:00Z"), Instant.parse("2026-12-01T10:15:00Z"),
        RecommendationSnapshot(Weather(BigDecimal("1.00"), BigDecimal.ZERO, "NONE", "None"),
            listOf(candidate, candidate.copy(itemId = 2))))
    private val events = mutableListOf<String>()
    private var inserted = true
    private var existing = ExistingRecommendation(command.ownerId, command.goal, command.inputVersion,
        command.startDeadline, command.input)
    private var policy = RequestRetention(month, month, true)
    private val transactions = object : AdmissionTransactions {
        override suspend fun <T> within(action: suspend (AdmissionTransaction) -> T): T {
            events += "begin"
            return action(object : AdmissionTransaction {
                override suspend fun retention(command: RecommendationCommand): RequestRetention {
                    events += "retention-lock"; return policy
                }
                override suspend fun insert(command: RecommendationCommand, traceparent: String?): Boolean {
                    events += "insert"; return inserted
                }
                override suspend fun existing(command: RecommendationCommand): ExistingRecommendation {
                    events += "existing"; return existing
                }
                override suspend fun replay(command: RecommendationCommand) { events += "replay" }
            }).also { events += "commit" }
        }
    }
    private val admission = AdmitRecommendation(transactions)

    @Test
    fun `canonical duplicate replays within retention transaction without mutating incoming order`() = runBlocking<Unit> {
        // given
        inserted = false
        existing = existing.copy(input = command.input.copy(
            candidates = command.input.candidates.reversed(),
            requiredItemIds = emptyList(),
            weather = command.input.weather.copy(temperatureC = BigDecimal.ONE)))

        // when
        admission.deliver(command, null) { events += "reject:$it" }

        // then
        assertThat(events).containsExactly("begin", "retention-lock", "insert", "existing", "replay", "commit")
        assertThat(command.input.candidates.map { it!!.itemId }).containsExactly(1, 2)
        assertThat(command.input.weather.temperatureC.scale()).isEqualTo(2)
        assertThat(command.input.requiredItemIds).isNull()
    }

    @Test
    fun `conflicting immutable deadline rejects inside the transaction without replay`() = runBlocking<Unit> {
        // given
        inserted = false
        existing = existing.copy(startDeadline = command.startDeadline.plusSeconds(1))

        // when
        admission.deliver(command, null) { events += "reject:$it" }

        // then
        assertThat(events).containsExactly("begin", "retention-lock", "insert", "existing", "reject:INPUT_CONFLICT", "commit")
    }

    @Test
    fun `accepted request does not replay`() = runBlocking<Unit> {
        // given / when
        admission.deliver(command, null) { events += "reject:$it" }

        // then
        assertThat(events).containsExactly("begin", "retention-lock", "insert", "commit")
    }

    @Test
    fun `unsupported version wins over invalid input without opening direct admission transaction`() = runBlocking<Unit> {
        // given
        val unsupported = command.copy(inputVersion = 2, ownerId = -1)

        // when
        val result = admission.accept(unsupported, null)

        // then
        assertThat(result).isEqualTo(AdmissionDecision.UNSUPPORTED_INPUT_VERSION)
        assertThat(events).isEmpty()
    }

    @Test
    fun `null candidate is rejected before persistence`() = runBlocking<Unit> {
        // given
        val invalid = command.copy(input = command.input.copy(candidates = listOf(null)))

        // when
        val result = admission.accept(invalid, null)

        // then
        assertThat(result).isEqualTo(AdmissionDecision.INVALID_INPUT)
        assertThat(events).isEmpty()
    }

    @Test
    fun `closed period is rejected under retention lock before insertion`() = runBlocking<Unit> {
        // given
        policy = policy.copy(closedBefore = month.plusMonths(1))

        // when
        val result = admission.accept(command, null)

        // then
        assertThat(result).isEqualTo(AdmissionDecision.REQUEST_PERIOD_CLOSED)
        assertThat(events).containsExactly("begin", "retention-lock", "commit")
    }

    @Test
    fun `invalid storage representation wins over period rules`() = runBlocking<Unit> {
        // given
        policy = policy.copy(closedBefore = month.plusMonths(1), validInput = false)

        // when
        val result = admission.accept(command, null)

        // then
        assertThat(result).isEqualTo(AdmissionDecision.INVALID_INPUT)
        assertThat(events).doesNotContain("insert")
    }

    @Test
    fun `capsule admission continues accepting empty required ids`() = runBlocking<Unit> {
        // given
        val capsule = command.copy(goal = SelectionGoal.CAPSULE, input = command.input.copy(requiredItemIds = emptyList()))

        // when
        val result = admission.accept(capsule, null)

        // then
        assertThat(result).isEqualTo(AdmissionDecision.ACCEPTED)
    }
}
