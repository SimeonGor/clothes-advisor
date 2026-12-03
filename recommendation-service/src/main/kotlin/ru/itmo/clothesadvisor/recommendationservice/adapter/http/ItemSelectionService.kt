package ru.itmo.clothesadvisor.recommendationservice.adapter.http

import org.springframework.stereotype.Service
import org.springframework.beans.factory.annotation.Qualifier
import ru.itmo.clothesadvisor.recommendationservice.application.SelectRecommendation
import ru.itmo.clothesadvisor.recommendationservice.application.port.SelectItems
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal

/** Wire facade; validation and goal policy are owned by the application. */
@Service
class ItemSelectionService(@Qualifier("syncSelectionProvider") provider: SelectItems) {
    private val selection = SelectRecommendation(provider)

    fun selectOutfit(request: ItemSelectionRequest): ItemSelectionResponse =
        selection.select(request.domain(), SelectionGoal.OUTFIT).wire()

    fun selectCapsule(request: ItemSelectionRequest): ItemSelectionResponse =
        selection.select(request.domain(), SelectionGoal.CAPSULE).wire()
}
