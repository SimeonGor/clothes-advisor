package ru.itmo.clothesadvisor.application.ai

internal enum class SelectionGoal { OUTFIT, CAPSULE }
internal enum class QueuedJobKind(val operation: String, val goal: SelectionGoal) {
    OUTFIT_SELECTION("CREATE_AI_OUTFIT", SelectionGoal.OUTFIT),
    OUTFIT_REPLACEMENT("CREATE_AI_OUTFIT_REPLACEMENT", SelectionGoal.OUTFIT),
    CAPSULE_SELECTION("CREATE_AI_CAPSULE", SelectionGoal.CAPSULE),
}
internal sealed interface QueuedSelection {
    val name: String
    val kind: QueuedJobKind
    val sourceId: Long? get() = null

    data class Outfit(override val name: String, val plan: SelectionPlan) : QueuedSelection {
        override val kind = QueuedJobKind.OUTFIT_SELECTION
    }
    data class Capsule(override val name: String, val plan: SelectionPlan) : QueuedSelection {
        override val kind = QueuedJobKind.CAPSULE_SELECTION
    }
    data class Replacement(override val name: String, override val sourceId: Long,
        val candidateItemIds: List<Long?>?, val replaceItemIds: List<Long?>) : QueuedSelection {
        override val kind = QueuedJobKind.OUTFIT_REPLACEMENT
    }
}
