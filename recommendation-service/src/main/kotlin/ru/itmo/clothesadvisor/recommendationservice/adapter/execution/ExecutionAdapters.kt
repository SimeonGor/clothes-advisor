package ru.itmo.clothesadvisor.recommendationservice.adapter.execution

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.SelectionPhotos
import ru.itmo.clothesadvisor.observability.FailureDiagnostics
import ru.itmo.clothesadvisor.recommendationservice.application.*
import ru.itmo.clothesadvisor.recommendationservice.application.port.*
import ru.itmo.clothesadvisor.recommendationservice.domain.*
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.domain
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.wire
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.PreparationFailure
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.ExecutionInputs
import ru.itmo.clothesadvisor.recommendationservice.adapter.ai.SelectionExecutionProvider
import ru.itmo.clothesadvisor.recommendationservice.adapter.persistence.ExecutionStore

/** Blocking bridges run only on the controller's boundedElastic thread or dedicated worker.
 * In particular, the provider's interrupted/uncertain result must reach the durable finish operation.
 */
internal class ProviderExecutionAdapter(private val client: SelectionExecutionProvider) : ExecutionProvider {
    override fun instructions(goal: SelectionGoal) = client.instructions(goal)
    override suspend fun select(goal: SelectionGoal, selection: Selection, instructions: SelectionInstructions,
        beforeSend: suspend () -> Unit): SelectedItems =
        client.select(goal, selection.wire(), instructions) { runBlocking { beforeSend() } }.domain()
}

internal class AsyncExecutionAdapter(private val store: ExecutionStore) : AsyncExecutions {
    override suspend fun expireWaiting() = store.expireWaiting()
    override suspend fun claim() = store.claimAsync()
    override suspend fun stillPreparing(execution: UUID) = store.stillPreparing(execution)
    override suspend fun start(job: Execution, instructions: SelectionInstructions) = store.startAsync(job, instructions)
    override suspend fun finish(execution: UUID, outcome: String, error: String?, response: SelectedItems?) =
        store.finish(execution, outcome, error, response?.wire())
}

internal class SyncExecutionAdapter(private val store: ExecutionStore) : SyncExecutions {
    override suspend fun claim() = store.claimSync()
    override suspend fun start(execution: UUID) = store.startSync(execution)
    override suspend fun finish(execution: UUID, outcome: String) = store.finish(execution, outcome)
}

internal class ExecutionPreparationAdapter(private val inputs: ExecutionInputs) : ExecutionPreparation {
    private val log = LoggerFactory.getLogger(ExecutionWorker::class.java)
    override fun photos(job: Execution): PreparedPhotos = object : PreparedPhotos {
        private val staged = SelectionPhotos()
        override suspend fun photo(candidate: CandidateSnapshot): SelectionPhoto = try {
            staged.add(inputs.photo(candidate))
        } catch (_: IOException) {
            throw PreparationFailure("dependency_unavailable")
        }

        override fun close() {
            try {
                staged.close()
            } catch (failure: IOException) {
                log.warn("AI worker staged photo cleanup failed jobId={}; reason={}", job.id, FailureDiagnostics.describe(failure))
            }
        }
    }
    override suspend fun validate(job: Execution) = inputs.validate(job)
    override suspend fun retryAfter(milliseconds: Long) { Thread.sleep(milliseconds) }
}
