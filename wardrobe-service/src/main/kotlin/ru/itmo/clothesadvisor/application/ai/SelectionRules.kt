package ru.itmo.clothesadvisor.application.ai

import ru.itmo.clothesadvisor.domain.ai.AiSelectionException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionFailure
import ru.itmo.clothesadvisor.domain.AccessDeniedException

internal object SelectionRules {
    fun authorized(requireAccess: () -> Unit): Boolean = try {
        requireAccess()
        true
    } catch (_: AccessDeniedException) {
        false
    } catch (error: AiSelectionException) {
        // A login that no longer owns the personal AI connection is not authorized.
        if (error.failure != AiSelectionFailure.UNAVAILABLE) throw error
        false
    }

    fun replacement(sourceIds: List<Long>, replacedIds: List<Long?>): Pair<Set<Long>, Set<Long>> {
        if (replacedIds.isEmpty() || replacedIds.any { it == null || it <= 0 } ||
            replacedIds.distinct().size != replacedIds.size || !sourceIds.containsAll(replacedIds)) {
            throw AiSelectionException(AiSelectionFailure.INVALID_REQUEST)
        }
        val replaced = replacedIds.filterNotNull().toSet()
        return sourceIds.filter { it !in replaced }.toSet() to replaced
    }
    fun capsuleExplanation(explanation: String?): String {
        if (explanation.isNullOrBlank() || explanation.length > 2000) throw AiSelectionException(AiSelectionFailure.INVALID_RESPONSE)
        return explanation
    }
}
