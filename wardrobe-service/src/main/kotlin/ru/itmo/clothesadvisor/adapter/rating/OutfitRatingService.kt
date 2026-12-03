package ru.itmo.clothesadvisor.adapter.rating

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.adapter.account.BlockingAccountClient
import ru.itmo.clothesadvisor.adapter.http.rating.CreateRatingRequest
import ru.itmo.clothesadvisor.adapter.http.rating.RatingHistoryResponse
import ru.itmo.clothesadvisor.adapter.http.rating.RatingResponse
import ru.itmo.clothesadvisor.adapter.http.rating.UpdateRatingRequest
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRating
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRatingHistory
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRatingId
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitRepository
import ru.itmo.clothesadvisor.adapter.persistence.messaging.WardrobeEventOutbox
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRatingHistoryRepository
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRatingRepository
import ru.itmo.clothesadvisor.adapter.persistence.rating.RatingCounts
import ru.itmo.clothesadvisor.application.port.rating.*
import ru.itmo.clothesadvisor.application.rating.*
import ru.itmo.clothesadvisor.adapter.http.rating.RatingVote

internal class RatingConflictException : RuntimeException()

@Service
internal class OutfitRatingService(
    private val outfits: OutfitRepository,
    private val accounts: BlockingAccountClient,
    private val ratings: OutfitRatingRepository,
    private val history: OutfitRatingHistoryRepository,
    private val outbox: WardrobeEventOutbox,
    transactionManager: PlatformTransactionManager,
) {
    private val writeTransaction = TransactionTemplate(transactionManager)
    private val readTransaction =
        TransactionTemplate(transactionManager).apply {
            isReadOnly = true
            isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
        }
    private val useCase = OutfitRatings(object : RatingsStore {
        override fun lockOutfitAuthor(ownerId: Long, outfitId: Long) = outfits.findLockedByIdAndOwnerId(outfitId, ownerId)?.authorId
        override fun lastVersion(outfitId: Long, stylistId: Long) = history.maxVersion(outfitId, stylistId)
        override fun find(outfitId: Long, stylistId: Long) = ratings.findById(OutfitRatingId(outfitId, stylistId))?.snapshot()
        override fun insert(outfitId: Long, stylistId: Long, vote: String, version: Long) =
            ratings.insert(OutfitRatingId(outfitId, stylistId), RatingVote.valueOf(vote), version)?.snapshot()
        override fun update(rating: RatingSnapshot, previousVersion: Long) = ratings.update(rating.row(), previousVersion).snapshot()
        override fun delete(rating: RatingSnapshot) = ratings.delete(rating.row())
        override fun archive(rating: RatingSnapshot) { history.insert(OutfitRatingHistory(rating.row())) }
        override fun publish(type: String, outfitId: Long, ownerId: Long) = outbox.outfit(type, outfitId, ownerId)
    })

    fun create(
        stylistId: Long,
        ownerId: Long,
        outfitId: Long,
        request: CreateRatingRequest,
    ): RatingResponse {
        accounts.requireStylistAccess(stylistId, ownerId)
        return writeTransaction.execute {
            ratingConflict { useCase.create(stylistId, ownerId, outfitId, request.vote.name).response() }
        }
    }

    fun update(
        stylistId: Long,
        ownerId: Long,
        outfitId: Long,
        request: UpdateRatingRequest,
    ): RatingResponse {
        accounts.requireStylistAccess(stylistId, ownerId)
        return writeTransaction.execute {
            ratingConflict { useCase.update(stylistId, ownerId, outfitId, request.version, request.vote.name).response() }
        }
    }

    fun withdraw(stylistId: Long, ownerId: Long, outfitId: Long, version: Long) {
        accounts.requireStylistAccess(stylistId, ownerId)
        writeTransaction.executeWithoutResult {
            ratingConflict { useCase.withdraw(stylistId, ownerId, outfitId, version) }
        }
    }

    fun counts(outfitIds: List<Long>): Map<Long, RatingCounts> =
        readTransaction.execute { ratings.counts(outfitIds).associateBy { it.outfitId } }

    fun ownRatings(stylistId: Long, outfitIds: List<Long>): Map<Long, RatingResponse> =
        readTransaction.execute {
            if (outfitIds.isEmpty()) emptyMap()
            else
                ratings.findAllByIdOutfitIdInAndIdStylistId(outfitIds, stylistId).associate {
                    it.id.outfitId to it.toResponse()
                }
        }

    fun history(ownerId: Long, outfitId: Long, pageable: Pageable): Page<RatingHistoryResponse> =
        readTransaction.execute {
            outfits.findByIdAndOwnerId(outfitId, ownerId) ?: throw EntityNotFoundException()
            history.timeline(outfitId, pageable).map {
                RatingHistoryResponse(it.stylistId, it.vote, it.version, it.modifiedAt, it.archivedAt)
            }
        }

    fun historyForClient(
        stylistId: Long,
        ownerId: Long,
        outfitId: Long,
        pageable: Pageable,
    ): Page<RatingHistoryResponse> {
        accounts.requireStylistAccess(stylistId, ownerId)
        return history(ownerId, outfitId, pageable)
    }

    fun archiveForDeletion(outfitId: Long) {
        writeTransaction.executeWithoutResult { history.archiveCurrent(outfitId) }
    }

    private fun OutfitRating.snapshot() = RatingSnapshot(id.outfitId, id.stylistId, vote.name, version, createdAt, modifiedAt)
    private fun RatingSnapshot.row() = OutfitRating(OutfitRatingId(outfitId, stylistId), RatingVote.valueOf(vote), createdAt, modifiedAt, version)
    private fun RatingSnapshot.response() = RatingResponse(RatingVote.valueOf(vote), version)
    private inline fun <T> ratingConflict(action: () -> T): T = try { action() } catch (_: RatingConflict) {
        throw RatingConflictException()
    }

    private fun OutfitRating.toResponse() = RatingResponse(vote, version)
}
