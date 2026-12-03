package ru.itmo.clothesadvisor.recommendationservice.application

import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import ru.itmo.clothesadvisor.recommendationservice.domain.AiSelectionException
import ru.itmo.clothesadvisor.recommendationservice.domain.AiSelectionFailure
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal
import ru.itmo.clothesadvisor.recommendationservice.application.port.AsyncExecutions
import ru.itmo.clothesadvisor.recommendationservice.application.port.SyncExecutions
import ru.itmo.clothesadvisor.recommendationservice.application.port.ExecutionProvider
import ru.itmo.clothesadvisor.recommendationservice.application.port.ExecutionPreparation
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionCandidate
import ru.itmo.clothesadvisor.recommendationservice.domain.Selection
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectedItems
import ru.itmo.clothesadvisor.recommendationservice.domain.RecommendationSnapshot

internal data class Execution(
    val month: LocalDate, val id: UUID, val goal: SelectionGoal, val input: RecommendationSnapshot,
    val execution: UUID, val deadline: Instant, val traceparent: String?,
)
data class SelectionInstructions(val model: String, val promptVersion: Long, val promptText: String)
internal class PreparationFailure(val code: String) : RuntimeException()
internal class TemporaryDependencyFailure : RuntimeException()

internal class ExecuteRecommendation(
    private val executions: AsyncExecutions,
    private val preparation: ExecutionPreparation,
    private val provider: ExecutionProvider,
) {
    suspend fun next(): Execution? {
        executions.expireWaiting()
        return executions.claim()
    }

    suspend fun execute(job: Execution) {
        val photos = preparation.photos(job)
        try {
            val candidates = job.input.candidates.map { supplied ->
                val candidate = requireNotNull(supplied)
                val image = prepare(job) { photos.photo(candidate) }
                SelectionCandidate(candidate.itemId, candidate.name, candidate.categoryCode, candidate.categoryName,
                    candidate.color, candidate.material, candidate.contentType, image)
            }
            val request = Selection(job.input.weather, candidates, job.input.occasion, job.input.preferredStyle,
                job.input.requiredItemIds, job.input.stylePreferences)
            prepare(job) { preparation.validate(job) }
            var started = false
            val response = try {
                prepare(job) {
                    try {
                        val instructions = provider.instructions(job.goal)
                        provider.select(job.goal, request, instructions) {
                            if (!executions.start(job, instructions)) throw PreparationFailure("queue_expired")
                            started = true
                        }
                    } catch (error: AiSelectionException) {
                        if (!started && error.failure == AiSelectionFailure.UNAVAILABLE) throw TemporaryDependencyFailure()
                        throw error
                    }
                }
            } catch (error: AiSelectionException) {
                when {
                    error.outcomeUnknown -> executions.finish(job.execution, "UNKNOWN", "ai_outcome_unknown")
                    error.failure == AiSelectionFailure.INVALID_RESPONSE ->
                        executions.finish(job.execution, "FAILED", "invalid_ai_response")
                    else -> executions.finish(job.execution, "FAILED", "selection_unavailable")
                }
                return
            }
            executions.finish(job.execution, "SUCCEEDED", response = response)
        } catch (failure: PreparationFailure) {
            executions.finish(job.execution, "FAILED", failure.code)
        } finally {
            photos.close()
        }
    }

    private suspend fun <T> prepare(job: Execution, action: suspend () -> T): T {
        repeat(3) { attempt ->
            if (!executions.stillPreparing(job.execution)) throw PreparationFailure("queue_expired")
            try {
                return action()
            } catch (_: TemporaryDependencyFailure) {
                if (attempt < 2) preparation.retryAfter(1000L shl attempt)
            }
        }
        throw PreparationFailure("dependency_unavailable")
    }
}

internal class ExecuteSynchronousSelection(
    private val executions: SyncExecutions,
    private val provider: ExecutionProvider,
) {
    suspend fun select(goal: SelectionGoal, selection: Selection): SelectedItems {
        val execution = executions.claim() ?: unavailable()
        val response = try {
            provider.select(goal, selection, provider.instructions(goal)) {
                if (!executions.start(execution)) unavailable()
            }
        } catch (error: AiSelectionException) {
            executions.finish(execution, if (error.outcomeUnknown) "UNKNOWN" else "FAILED")
            throw error
        }
        if (!executions.finish(execution, "SUCCEEDED")) unavailable()
        return response
    }

    private fun unavailable(): Nothing = throw AiSelectionException(AiSelectionFailure.UNAVAILABLE)
}
