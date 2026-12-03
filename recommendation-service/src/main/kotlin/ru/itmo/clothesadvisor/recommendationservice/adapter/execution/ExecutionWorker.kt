package ru.itmo.clothesadvisor.recommendationservice.adapter.execution

import io.micrometer.tracing.Span
import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import ru.itmo.clothesadvisor.observability.DurableTrace
import ru.itmo.clothesadvisor.observability.FailureDiagnostics
import ru.itmo.clothesadvisor.recommendationservice.application.ExecuteRecommendation
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.ExecutionInputs
import ru.itmo.clothesadvisor.recommendationservice.adapter.ai.SelectionExecutionProvider
import ru.itmo.clothesadvisor.recommendationservice.adapter.persistence.ExecutionStore

@Component
@ConditionalOnProperty("app.ai-worker.enabled", havingValue = "true")
internal class ExecutionWorker(
    private val store: ExecutionStore,
    private val inputs: ExecutionInputs,
    private val client: SelectionExecutionProvider,
    private val trace: DurableTrace = DurableTrace.disabled,
) {
    private val workflow = ExecuteRecommendation(
        AsyncExecutionAdapter(store), ExecutionPreparationAdapter(inputs), ProviderExecutionAdapter(client),
    )

    // External calls can occupy this thread for a minute. Outbox and config polling run independently.
    private val polling = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("ai-worker").factory())
    private val log = LoggerFactory.getLogger(javaClass)

    @PostConstruct
    fun start() {
        polling.scheduleWithFixedDelay({
            try {
                tick()
            } catch (failure: Exception) {
                log.warn("AI worker iteration failed; inspect the durable execution slot; reason={}", FailureDiagnostics.describe(failure))
            }
        }, 0, 1, TimeUnit.SECONDS)
    }

    @PreDestroy
    fun stop() { polling.shutdownNow() }

    fun tick() = runBlocking {
        val job = workflow.next() ?: return@runBlocking
        trace.child(job.traceparent, "ai-selection execute", Span.Kind.CONSUMER) { traceparent ->
            require(job.input.candidates.none { it == null }) { "Stored selection contains a missing candidate" }
            if (traceparent != null && !store.rememberExecutionTrace(job.execution, traceparent)) return@child
            log.info("Executing AI selection jobId={}", job.id)
            runBlocking { workflow.execute(job) }
        }
    }
}
