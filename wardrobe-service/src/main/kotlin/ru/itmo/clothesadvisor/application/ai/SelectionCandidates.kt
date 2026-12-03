package ru.itmo.clothesadvisor.application.ai

import ru.itmo.clothesadvisor.application.port.ai.SelectionCandidatesStore

import java.util.UUID
import ru.itmo.clothesadvisor.application.outfit.Weather
import ru.itmo.clothesadvisor.domain.AccessDeniedException
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionFailure

internal data class CandidateCategory(val code: String, val name: String)
internal data class CandidateItem(val id: Long, val name: String, val category: CandidateCategory,
    val color: String, val material: String, val available: Boolean)
internal data class CandidatePhoto(val id: Long, val fileId: UUID, val contentType: String, val sizeBytes: Long)
internal data class PreparedCandidate(val item: CandidateItem, val photo: CandidatePhoto) { val photoId get() = photo.id }
internal data class PreparedCandidates(val weather: SelectionWeather, val candidates: List<PreparedCandidate>,
    val stylePreferences: SelectionStylePreferences?)
internal data class CandidateCriteria(val weather: Weather, val candidateItemIds: List<Long?>?, val requiredItemIds: Set<Long>?, val excludedIds: Set<Long>)
internal class SelectionCandidates(private val store: SelectionCandidatesStore) {
    fun snapshot(ownerId: Long, criteria: CandidateCriteria, occasion: String?, preferredStyle: String?): SelectionInput {
        val prepared = prepare(ownerId, criteria)
        return SelectionInput(prepared.weather, occasion, preferredStyle, prepared.stylePreferences,
            criteria.requiredItemIds.orEmpty().toList(), prepared.candidates.map { (item, photo) ->
                if (photo.contentType !in setOf("image/jpeg", "image/png")) invalidRequest()
                SelectionCandidate(item.id, item.name, item.category.code, item.category.name, item.color,
                    item.material, photo.id, photo.fileId, photo.contentType, photo.sizeBytes)
            })
    }

    fun prepare(ownerId: Long, criteria: CandidateCriteria): PreparedCandidates {
        val ids = criteria.candidateItemIds
        val requiredItemIds = criteria.requiredItemIds
        val excludedIds = criteria.excludedIds
        if (ids != null && (ids.isEmpty() || ids.any { it == null || it <= 0 } || ids.distinct().size != ids.size)) invalidRequest()
        val precipitation = store.precipitation(criteria.weather.precipitationTypeId) ?: invalidRequest()
        val offered = if (ids == null) {
            store.availableItems(ownerId, excludedIds, 21).also { if (it.size > 20) invalidRequest() }
        } else store.ownedItems(ownerId, ids.map { requireNotNull(it) }).also {
            if (it.size != ids.size) throw EntityNotFoundException()
        }
        val offeredItems = offered.filter { it.id !in excludedIds && it.available }
        val requiredItems = if (requiredItemIds.isNullOrEmpty()) emptyList() else store.ownedItems(ownerId, requiredItemIds).also {
            if (it.size != requiredItemIds.size) sourceChanged()
            if (it.any { item -> !item.available }) invalidRequest()
        }
        val candidates = (offeredItems + requiredItems).distinctBy { it.id }.mapNotNull { item ->
            val photo = store.firstPhoto(item.id)
            if (photo == null && requiredItemIds?.contains(item.id) == true) invalidRequest()
            photo?.let { PreparedCandidate(item, it) }
        }
        if (candidates.size !in 1..20 || (requiredItemIds != null && candidates.none { it.item.id !in requiredItemIds })) invalidRequest()
        return PreparedCandidates(SelectionWeather(criteria.weather.temperatureC, criteria.weather.windSpeedMps,
            precipitation.first, precipitation.second), candidates, store.preferences(ownerId))
    }
    fun validateCurrent(ownerId: Long, candidates: List<PreparedCandidate>) {
        val current = store.lockItems(ownerId, candidates.map { it.item.id })
        if (current.size != candidates.size || current.any { !it.available }) sourceChanged()
        candidates.forEach { if (!store.photoExists(ownerId, it.item.id, it.photoId)) sourceChanged() }
    }
    fun validateSelection(ids: List<Long>, candidates: Set<Long>, required: Set<Long>?) {
        if (ids.isEmpty() || ids.distinct().size != ids.size || ids.any { it !in candidates } ||
            (required != null && (!ids.containsAll(required) || ids.none { it !in required }))) {
            throw AiSelectionException(AiSelectionFailure.INVALID_RESPONSE)
        }
    }
    private fun invalidRequest(): Nothing = throw AiSelectionException(AiSelectionFailure.INVALID_REQUEST)
    private fun sourceChanged(): Nothing = throw AiSelectionException(AiSelectionFailure.SOURCE_CHANGED)
}

internal object SelectionAccess {
    fun requireAccess(role: String, login: String, ownerLogin: String) {
        if (role != "USER") throw AccessDeniedException("Access denied")
        if (ownerLogin.isBlank() || login != ownerLogin) throw AiSelectionException(AiSelectionFailure.UNAVAILABLE)
    }
}
