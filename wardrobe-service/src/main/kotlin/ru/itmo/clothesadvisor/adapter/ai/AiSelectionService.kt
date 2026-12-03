package ru.itmo.clothesadvisor.adapter.ai

import io.micrometer.core.instrument.MeterRegistry
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.application.ai.*
import ru.itmo.clothesadvisor.application.port.ai.*
import ru.itmo.clothesadvisor.application.idempotency.CommandCompletion
import ru.itmo.clothesadvisor.adapter.recommendation.RecommendationClient
import ru.itmo.clothesadvisor.adapter.recommendation.ItemSelectionCandidate
import ru.itmo.clothesadvisor.adapter.recommendation.ItemSelectionRequest
import ru.itmo.clothesadvisor.adapter.recommendation.ItemSelectionResponse
import ru.itmo.clothesadvisor.adapter.recommendation.SelectionPhotos
import ru.itmo.clothesadvisor.domain.AccessDeniedException
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionFailure
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItem
import ru.itmo.clothesadvisor.domain.wardrobe.WardrobeItemAvailability
import ru.itmo.clothesadvisor.adapter.persistence.preferences.StylePreferencesRepository
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemPhotoRepository
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemRepository
import ru.itmo.clothesadvisor.adapter.persistence.weather.PrecipitationTypeRepository
import ru.itmo.clothesadvisor.adapter.account.CurrentUserService
import ru.itmo.clothesadvisor.adapter.wardrobe.WardrobeItemPhotoService

@Service
internal class AiSelectionService(
    private val currentUsers: CurrentUserService,
    private val items: WardrobeItemRepository,
    private val photos: WardrobeItemPhotoRepository,
    private val precipitation: PrecipitationTypeRepository,
    private val preferences: StylePreferencesRepository,
    private val photoContent: WardrobeItemPhotoService,
    private val recommendation: RecommendationClient,
    transactionManager: PlatformTransactionManager,
    meters: MeterRegistry,
    @Value("\${app.openai.owner-login:user}") private val ownerLogin: String,
) {
    private val active = AtomicBoolean()
    private val rejected = meters.counter("wardrobe.ai.rejected")
    private val successfulDuration = meters.timer("wardrobe.ai.duration", "outcome", "success")
    private val failedDuration = meters.timer("wardrobe.ai.duration", "outcome", "failure")
    private val transaction =
        TransactionTemplate(transactionManager).apply {
            isolationLevel = TransactionDefinition.ISOLATION_READ_COMMITTED
        }

    private val candidates = SelectionCandidates(object : SelectionCandidatesStore {
        override fun precipitation(id: Long) = precipitation.findById(id)?.let { it.code to it.name }
        override fun availableItems(ownerId: Long, excludedIds: Set<Long>, limit: Int) =
            (if (excludedIds.isEmpty()) items.findAvailableOwnedItemsWithPhotos(ownerId, limit)
             else items.findAvailableOwnedItemsWithPhotosExcluding(ownerId, excludedIds, limit)).map { it.candidate() }
        override fun ownedItems(ownerId: Long, ids: Collection<Long>) = items.findAllByOwnerIdAndIdInOrderByIdAsc(ownerId, ids).map { it.candidate() }
        override fun firstPhoto(itemId: Long) = photos.findFirstByItemIdOrderByIdAsc(itemId)?.let {
            CandidatePhoto(requireNotNull(it.id), it.fileId, it.contentType, it.sizeBytes)
        }
        override fun preferences(ownerId: Long) = preferences.findByOwnerId(ownerId)?.let {
            SelectionStylePreferences(it.preferredColorsAndMaterials, it.avoidances, it.additionalWishes)
        }
        override fun lockItems(ownerId: Long, ids: List<Long>) = items.lockOwnedItemsForShare(ownerId, ids).map { it.candidate() }
        override fun photoExists(ownerId: Long, itemId: Long, photoId: Long) = photos.findByIdAndItemIdAndItemOwnerId(photoId, itemId, ownerId) != null
    })

    private fun WardrobeItem.candidate() = CandidateItem(requireNotNull(id), name, CandidateCategory(category.code, category.name),
        color, material, availability == WardrobeItemAvailability.AVAILABLE)

    init {
        meters.gauge("wardrobe.ai.active", active) { if (it.get()) 1.0 else 0.0 }
    }

    fun <T : Any> select(
        ownerId: Long,
        completion: CommandCompletion,
        goal: AiSelectionGoal = AiSelectionGoal.OUTFIT,
        prepare: () -> SelectionPlan,
        save: (SelectionPlan, ItemSelectionResponse) -> T,
    ): T {
        if (!active.compareAndSet(false, true)) {
            rejected.increment()
            throw AiSelectionException(AiSelectionFailure.UNAVAILABLE)
        }

        val started = System.nanoTime()
        var succeeded = false
        try {
            return SelectionPhotos().use { files ->
                val plan = prepare()
                val prepared = transaction.execute {
                    candidates.prepare(ownerId, plan.candidates)
                }

                val images = prepared.candidates.map { loadCandidatePhoto(ownerId, it, files) }

                requireAccess(ownerId)
                val request = ItemSelectionRequest(
                    prepared.weather, images, plan.occasion, plan.preferredStyle,
                    plan.candidates.requiredItemIds?.toList(), prepared.stylePreferences,
                )
                val response = when (goal) {
                    AiSelectionGoal.OUTFIT -> recommendation.select(request)
                    AiSelectionGoal.CAPSULE -> recommendation.selectCapsule(request)
                }
                candidates.validateSelection(
                    response.itemIds, prepared.candidates.map { it.item.id }.toSet(),
                    plan.candidates.requiredItemIds,
                )
                requireAccess(ownerId)

                val saved = completion.commit {
                    transaction.execute {
                        candidates.validateCurrent(ownerId, prepared.candidates)
                        save(plan, response)
                    }
                }
                succeeded = true
                saved
            }
        } catch (_: IOException) {
            throw AiSelectionException(AiSelectionFailure.UNAVAILABLE)
        } finally {
            active.set(false)
            val duration = if (succeeded) successfulDuration else failedDuration
            duration.record(System.nanoTime() - started, TimeUnit.NANOSECONDS)
        }
    }

    private fun loadCandidatePhoto(ownerId: Long, candidate: PreparedCandidate, files: SelectionPhotos): ItemSelectionCandidate {
        val item = candidate.item
        requireAccess(ownerId)
        val content = try {
            photoContent.getContent(ownerId, item.id, candidate.photoId)
        } catch (_: EntityNotFoundException) {
            throw AiSelectionException(AiSelectionFailure.SOURCE_CHANGED)
        }
        requireAccess(ownerId)

        return ItemSelectionCandidate(
            item.id, item.name, item.category.code, item.category.name,
            item.color, item.material, content.contentType, files.add(content.bytes),
        )
    }

    fun snapshot(ownerId: Long, plan: SelectionPlan): SelectionInput = transaction.execute {
        candidates.snapshot(ownerId, plan.candidates, plan.occasion, plan.preferredStyle)
    }

    fun requireAccess(ownerId: Long) {
        val user =
            try {
                currentUsers.requireActive(ownerId)
            } catch (_: EntityNotFoundException) {
                throw AccessDeniedException("Access denied")
            }
        SelectionAccess.requireAccess(user.role.name, user.login, ownerLogin)
    }
}
