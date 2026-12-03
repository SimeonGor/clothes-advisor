package ru.itmo.clothesadvisor.application.port.ai

import ru.itmo.clothesadvisor.application.ai.CandidateItem
import ru.itmo.clothesadvisor.application.ai.CandidatePhoto
import ru.itmo.clothesadvisor.application.ai.SelectionStylePreferences

internal interface SelectionCandidatesStore {
    fun precipitation(id: Long): Pair<String, String>?
    fun availableItems(ownerId: Long, excludedIds: Set<Long>, limit: Int): List<CandidateItem>
    fun ownedItems(ownerId: Long, ids: Collection<Long>): List<CandidateItem>
    fun firstPhoto(itemId: Long): CandidatePhoto?
    fun preferences(ownerId: Long): SelectionStylePreferences?
    fun lockItems(ownerId: Long, ids: List<Long>): List<CandidateItem>
    fun photoExists(ownerId: Long, itemId: Long, photoId: Long): Boolean
}
