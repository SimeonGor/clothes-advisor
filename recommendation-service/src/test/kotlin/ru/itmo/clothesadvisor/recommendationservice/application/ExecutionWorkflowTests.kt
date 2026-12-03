package ru.itmo.clothesadvisor.recommendationservice.application

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.Test
import ru.itmo.clothesadvisor.recommendationservice.domain.AiSelectionException
import ru.itmo.clothesadvisor.recommendationservice.domain.AiSelectionFailure
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal
import ru.itmo.clothesadvisor.recommendationservice.application.port.AsyncExecutions
import ru.itmo.clothesadvisor.recommendationservice.application.port.SyncExecutions
import ru.itmo.clothesadvisor.recommendationservice.application.port.ExecutionProvider
import ru.itmo.clothesadvisor.recommendationservice.application.port.PreparedPhotos
import ru.itmo.clothesadvisor.recommendationservice.application.port.ExecutionPreparation
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionPhoto
import ru.itmo.clothesadvisor.recommendationservice.domain.Weather
import ru.itmo.clothesadvisor.recommendationservice.domain.Selection
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectedItems
import ru.itmo.clothesadvisor.recommendationservice.domain.CandidateSnapshot
import ru.itmo.clothesadvisor.recommendationservice.domain.RecommendationSnapshot

internal class ExecutionWorkflowTests {
    private val events = mutableListOf<String>()
    private val prompt = SelectionInstructions("model", 8, "trusted prompt")
    private val result = SelectedItems(listOf(1), "Suitable")
    private val job = Execution(LocalDate.of(2026, 12, 1), UUID.randomUUID(), SelectionGoal.OUTFIT,
        RecommendationSnapshot(Weather(BigDecimal.ONE, BigDecimal.ZERO, "NONE", "None"),
            listOf(CandidateSnapshot(1, "Shirt", "TOP", "Top", "White", "Cotton",
                11, UUID.randomUUID(), "image/png", 3))),
        UUID.randomUUID(), Instant.parse("2026-12-01T10:00:00Z"), null)
    private var preparing = true
    private var startAllowed = true
    private var providerAttempts = 0
    private var beforeCall: () -> Unit = {}
    private var afterCall: () -> Unit = {}
    private var validation: () -> Unit = {}

    private val executions = object : AsyncExecutions {
        override suspend fun expireWaiting() { events += "expire" }
        override suspend fun claim(): Execution { events += "claim"; return job }
        override suspend fun stillPreparing(execution: UUID): Boolean { events += "lease"; return preparing }
        override suspend fun start(job: Execution, instructions: SelectionInstructions): Boolean {
            assertThat(instructions).isSameAs(prompt)
            events += "pin-and-start"
            return startAllowed
        }
        override suspend fun finish(execution: UUID, outcome: String, error: String?, response: SelectedItems?): Boolean {
            assertThat(execution).isEqualTo(job.execution)
            events += "finish:$outcome:$error"
            if (outcome == "SUCCEEDED") assertThat(response).isEqualTo(result)
            return true
        }
    }
    private val preparation = object : ExecutionPreparation {
        override fun photos(job: Execution) = object : PreparedPhotos {
            override suspend fun photo(candidate: CandidateSnapshot): SelectionPhoto {
                events += "photo"
                return SelectionPhoto { "AQID".byteInputStream() }
            }
            override fun close() { events += "close" }
        }
        override suspend fun validate(job: Execution) { events += "validate"; validation() }
        override suspend fun retryAfter(milliseconds: Long) { events += "retry:$milliseconds" }
    }
    private val provider = object : ExecutionProvider {
        override fun instructions(goal: SelectionGoal): SelectionInstructions { events += "prompt"; return prompt }
        override suspend fun select(goal: SelectionGoal, selection: Selection, instructions: SelectionInstructions,
            beforeSend: suspend () -> Unit): SelectedItems {
            providerAttempts++
            beforeCall()
            beforeSend()
            events += "send"
            afterCall()
            return result
        }
    }
    private val workflow = ExecuteRecommendation(executions, preparation, provider)

    @Test
    fun `worker expires queue before claiming and pins prompt before sending`() = runBlocking<Unit> {
        // given / when
        workflow.execute(requireNotNull(workflow.next()))

        // then
        assertThat(events).containsExactly("expire", "claim", "lease", "photo", "lease", "validate",
            "lease", "prompt", "pin-and-start", "send", "finish:SUCCEEDED:null", "close")
    }

    @Test
    fun `temporary provider preparation retries before start without repeating photo or validation`() = runBlocking<Unit> {
        // given
        beforeCall = { if (providerAttempts < 3) throw AiSelectionException(AiSelectionFailure.UNAVAILABLE) }

        // when
        workflow.execute(job)

        // then
        assertThat(providerAttempts).isEqualTo(3)
        assertThat(events.filter { it.startsWith("retry:") }).containsExactly("retry:1000", "retry:2000")
        assertThat(events.count { it == "photo" }).isEqualTo(1)
        assertThat(events.count { it == "validate" }).isEqualTo(1)
        assertThat(events.count { it == "send" }).isEqualTo(1)
        assertThat(events.takeLast(2)).containsExactly("finish:SUCCEEDED:null", "close")
    }

    @Test
    fun `uncertain provider result is durable unknown and never retried`() = runBlocking<Unit> {
        // given
        afterCall = { throw AiSelectionException(AiSelectionFailure.UNAVAILABLE, outcomeUnknown = true) }

        // when
        workflow.execute(job)

        // then
        assertThat(providerAttempts).isEqualTo(1)
        assertThat(events).doesNotContain("retry:1000")
        assertThat(events.takeLast(2)).containsExactly("finish:UNKNOWN:ai_outcome_unknown", "close")
    }

    @Test
    fun `known provider unavailability after start is terminal without retry`() = runBlocking<Unit> {
        // given
        afterCall = { throw AiSelectionException(AiSelectionFailure.UNAVAILABLE) }

        // when
        workflow.execute(job)

        // then
        assertThat(providerAttempts).isEqualTo(1)
        assertThat(events.takeLast(2)).containsExactly("finish:FAILED:selection_unavailable", "close")
    }

    @Test
    fun `lost lease after validation prevents prompt and send`() = runBlocking<Unit> {
        // given
        validation = { preparing = false }

        // when
        workflow.execute(job)

        // then
        assertThat(providerAttempts).isZero()
        assertThat(events).doesNotContain("prompt", "pin-and-start", "send")
        assertThat(events.takeLast(2)).containsExactly("finish:FAILED:queue_expired", "close")
    }

    @Test
    fun `failed start fence prevents the external call`() = runBlocking<Unit> {
        // given
        startAllowed = false

        // when
        workflow.execute(job)

        // then
        assertThat(events).doesNotContain("send")
        assertThat(events.takeLast(2)).containsExactly("finish:FAILED:queue_expired", "close")
    }

    @Test
    fun `exhausted preparation retries fail dependency without starting`() = runBlocking<Unit> {
        // given
        validation = { throw TemporaryDependencyFailure() }

        // when
        workflow.execute(job)

        // then
        assertThat(events.filter { it.startsWith("retry:") }).containsExactly("retry:1000", "retry:2000")
        assertThat(events).doesNotContain("prompt", "pin-and-start", "send")
        assertThat(events.takeLast(2)).containsExactly("finish:FAILED:dependency_unavailable", "close")
    }

    @Test
    fun `unexpected preparation failure closes photos and leaves durable recovery to storage`() {
        // given
        val error = IllegalStateException("storage unavailable")
        validation = { throw error }

        // when
        val actual = catchThrowable { runBlocking { workflow.execute(job) } }

        // then
        assertThat(actual).isSameAs(error)
        assertThat(events.last()).isEqualTo("close")
        assertThat(events.none { it.startsWith("finish:") }).isTrue()
    }

    @Test
    fun `cancellation after start closes photos and leaves the execution fenced for recovery`() {
        // given
        val cancelled = java.util.concurrent.CancellationException("cancelled")
        afterCall = { throw cancelled }

        // when
        val actual = catchThrowable { runBlocking { workflow.execute(job) } }

        // then
        assertThat(actual).isSameAs(cancelled)
        assertThat(events).contains("pin-and-start", "send")
        assertThat(events.last()).isEqualTo("close")
        assertThat(events.none { it.startsWith("finish:") || it.startsWith("retry:") }).isTrue()
    }

    @Test
    fun `synchronous unknown outcome finishes once before propagating failure`() {
        // given
        val failure = AiSelectionException(AiSelectionFailure.TIMEOUT, outcomeUnknown = true)
        afterCall = { throw failure }
        val synchronous = ExecuteSynchronousSelection(syncExecutions(), provider)

        // when
        val actual = catchThrowable { runBlocking {
            synchronous.select(job.goal, Selection(job.input.weather, emptyList()))
        } }

        // then
        assertThat(actual).isSameAs(failure)
        assertThat(events).containsExactly("claim-sync", "prompt", "start-sync", "send", "finish-sync:UNKNOWN")
    }

    @Test
    fun `synchronous result is rejected when durable completion loses the fence`() {
        // given
        val synchronous = ExecuteSynchronousSelection(syncExecutions(finishAllowed = false), provider)

        // when
        val actual = catchThrowable { runBlocking {
            synchronous.select(job.goal, Selection(job.input.weather, emptyList()))
        } }

        // then
        assertThat(actual).isInstanceOfSatisfying(AiSelectionException::class.java) {
            assertThat(it.failure).isEqualTo(AiSelectionFailure.UNAVAILABLE)
        }
        assertThat(events.last()).isEqualTo("finish-sync:SUCCEEDED")
    }

    private fun syncExecutions(finishAllowed: Boolean = true) = object : SyncExecutions {
        override suspend fun claim(): UUID { events += "claim-sync"; return job.execution }
        override suspend fun start(execution: UUID): Boolean { events += "start-sync"; return true }
        override suspend fun finish(execution: UUID, outcome: String): Boolean {
            events += "finish-sync:$outcome"
            return finishAllowed
        }
    }
}
