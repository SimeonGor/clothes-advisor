package ru.itmo.clothesadvisor.recommendationservice.application.port

import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal
import ru.itmo.clothesadvisor.recommendationservice.domain.Selection
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectedItems

fun interface SelectItems {
    fun select(goal: SelectionGoal, selection: Selection): SelectedItems
}
