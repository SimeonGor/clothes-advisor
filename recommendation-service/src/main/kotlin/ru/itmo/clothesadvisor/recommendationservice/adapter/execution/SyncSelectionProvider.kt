package ru.itmo.clothesadvisor.recommendationservice.adapter.execution

import kotlinx.coroutines.runBlocking
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Component
import org.springframework.transaction.TransactionException
import ru.itmo.clothesadvisor.recommendationservice.application.ExecuteSynchronousSelection
import ru.itmo.clothesadvisor.recommendationservice.application.port.SelectItems
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectedItems
import ru.itmo.clothesadvisor.recommendationservice.domain.Selection
import ru.itmo.clothesadvisor.recommendationservice.domain.AiSelectionException
import ru.itmo.clothesadvisor.recommendationservice.domain.AiSelectionFailure
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal
import ru.itmo.clothesadvisor.recommendationservice.adapter.ai.SelectionExecutionProvider
import ru.itmo.clothesadvisor.recommendationservice.adapter.persistence.ExecutionStore

@Component("syncSelectionProvider")
@ConditionalOnProperty("spring.r2dbc.url")
internal class SyncSelectionProvider(
    store: ExecutionStore,
    client: SelectionExecutionProvider,
) : SelectItems {
    private val execution = ExecuteSynchronousSelection(SyncExecutionAdapter(store), ProviderExecutionAdapter(client))

    override fun select(goal: SelectionGoal, selection: Selection): SelectedItems {
        try {
            return runBlocking { execution.select(goal, selection) }
        } catch (_: DataAccessException) {
            unavailable()
        } catch (_: TransactionException) {
            unavailable()
        }
    }

    private fun unavailable(): Nothing = throw AiSelectionException(AiSelectionFailure.UNAVAILABLE)
}
