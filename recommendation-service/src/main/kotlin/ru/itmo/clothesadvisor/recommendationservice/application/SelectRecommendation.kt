package ru.itmo.clothesadvisor.recommendationservice.application

import ru.itmo.clothesadvisor.recommendationservice.domain.AiSelectionException
import ru.itmo.clothesadvisor.recommendationservice.domain.AiSelectionFailure
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectionGoal
import ru.itmo.clothesadvisor.recommendationservice.domain.Selection
import ru.itmo.clothesadvisor.recommendationservice.domain.SelectedItems
import ru.itmo.clothesadvisor.recommendationservice.application.port.SelectItems

class SelectRecommendation(private val provider: SelectItems) {
    fun select(request: Selection, goal: SelectionGoal): SelectedItems {
        if (goal == SelectionGoal.CAPSULE && request.requiredItemIds != null) invalidRequest()
        if ((request.occasion?.length ?: 0) > 300 || (request.preferredStyle?.length ?: 0) > 300) invalidRequest()
        request.stylePreferences?.let {
            if (it.preferredColorsAndMaterials.length > 2000 || it.avoidances.length > 2000 ||
                it.additionalWishes.length > 2000) invalidRequest()
        }
        if (request.candidates.size !in 1..20 || request.weather.windSpeedMps.signum() < 0) invalidRequest()
        request.candidates.forEach {
            if (it == null || it.itemId <= 0 || it.contentType !in setOf("image/jpeg", "image/png")) invalidRequest()
        }
        val allowed = request.candidates.map { it!!.itemId }.toSet()
        if (allowed.size != request.candidates.size) invalidRequest()
        request.requiredItemIds?.let {
            if (it.distinct().size != it.size || it.any { id -> id == null || id <= 0 || id !in allowed }) invalidRequest()
        }
        return try {
            provider.select(goal, request)
        } catch (error: AiSelectionException) {
            if (error.failure != AiSelectionFailure.NO_SELECTION) throw error
            throw AiSelectionException(when (goal) {
                SelectionGoal.OUTFIT -> AiSelectionFailure.NO_OUTFIT
                SelectionGoal.CAPSULE -> AiSelectionFailure.NO_CAPSULE
            })
        }
    }

    private fun invalidRequest(): Nothing = throw AiSelectionException(AiSelectionFailure.INVALID_REQUEST)
}
