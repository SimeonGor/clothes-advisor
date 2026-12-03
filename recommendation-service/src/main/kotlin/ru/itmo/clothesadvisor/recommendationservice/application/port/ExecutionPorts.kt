package ru.itmo.clothesadvisor.recommendationservice.application.port

import java.util.UUID
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal
import ru.itmo.clothesadvisor.recommendationservice.application.Execution
import ru.itmo.clothesadvisor.recommendationservice.application.SelectionInstructions
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionPhoto
import ru.itmo.clothesadvisor.recommendationservice.domain.Selection
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectedItems
import ru.itmo.clothesadvisor.recommendationservice.domain.CandidateSnapshot

internal interface AsyncExecutions {
    suspend fun expireWaiting()
    suspend fun claim(): Execution?
    suspend fun stillPreparing(execution: UUID): Boolean
    suspend fun start(job: Execution, instructions: SelectionInstructions): Boolean
    suspend fun finish(execution: UUID, outcome: String, error: String? = null, response: SelectedItems? = null): Boolean
}

internal interface SyncExecutions {
    suspend fun claim(): UUID?
    suspend fun start(execution: UUID): Boolean
    suspend fun finish(execution: UUID, outcome: String): Boolean
}

internal interface ExecutionProvider {
    fun instructions(goal: SelectionGoal): SelectionInstructions
    /** The fence must complete durably immediately before the adapter commits to the external call. */
    suspend fun select(goal: SelectionGoal, selection: Selection, instructions: SelectionInstructions,
        beforeSend: suspend () -> Unit): SelectedItems
}

internal interface PreparedPhotos {
    suspend fun photo(candidate: CandidateSnapshot): SelectionPhoto
    fun close()
}
internal interface ExecutionPreparation {
    fun photos(job: Execution): PreparedPhotos
    suspend fun validate(job: Execution)
    suspend fun retryAfter(milliseconds: Long)
}
