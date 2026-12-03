package ru.itmo.clothesadvisor.recommendationservice.adapter.ai

import ru.itmo.clothesadvisor.recommendationservice.adapter.http.ItemSelectionRequest
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.ItemSelectionResponse
import ru.itmo.clothesadvisor.recommendationservice.application.SelectionInstructions
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal

internal interface SelectionExecutionProvider {
    fun instructions(goal: SelectionGoal): SelectionInstructions

    /** Calls beforeSend after preparing the request, immediately before committing to the external call. */
    fun select(
        goal: SelectionGoal,
        selection: ItemSelectionRequest,
        instructions: SelectionInstructions,
        beforeSend: () -> Unit,
    ): ItemSelectionResponse
}
