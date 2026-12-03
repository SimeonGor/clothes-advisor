package ru.itmo.clothesadvisor.application.rating

import ru.itmo.clothesadvisor.application.port.rating.RatingsStore

import java.time.Instant
import ru.itmo.clothesadvisor.domain.AccessDeniedException
import ru.itmo.clothesadvisor.domain.EntityNotFoundException

internal class RatingConflict : RuntimeException()
internal data class RatingSnapshot(
    val outfitId: Long, val stylistId: Long, val vote: String, val version: Long,
    val createdAt: Instant, val modifiedAt: Instant,
)
internal class OutfitRatings(private val store: RatingsStore) {
    fun create(stylistId: Long, ownerId: Long, outfitId: Long, vote: String): RatingSnapshot {
        lock(stylistId, ownerId, outfitId)
        val version = (store.lastVersion(outfitId, stylistId) ?: 0) + 1
        val saved = store.insert(outfitId, stylistId, vote, version) ?: throw RatingConflict()
        store.publish("OutfitRatingChanged", outfitId, ownerId)
        return saved
    }
    fun update(stylistId: Long, ownerId: Long, outfitId: Long, version: Long, vote: String): RatingSnapshot {
        lock(stylistId, ownerId, outfitId)
        val previous = find(outfitId, stylistId, version)
        val saved = store.update(previous.copy(vote = vote, version = previous.version + 1), version)
        store.archive(previous)
        if (previous.vote != saved.vote) store.publish("OutfitRatingChanged", outfitId, ownerId)
        return saved
    }
    fun withdraw(stylistId: Long, ownerId: Long, outfitId: Long, version: Long) {
        lock(stylistId, ownerId, outfitId)
        val previous = find(outfitId, stylistId, version)
        store.delete(previous)
        store.archive(previous)
        store.publish("OutfitRatingWithdrawn", outfitId, ownerId)
    }
    private fun find(outfitId: Long, stylistId: Long, version: Long): RatingSnapshot {
        val previous = store.find(outfitId, stylistId) ?: throw EntityNotFoundException()
        if (previous.version != version) throw RatingConflict()
        return previous
    }
    private fun lock(stylistId: Long, ownerId: Long, outfitId: Long) {
        val author = store.lockOutfitAuthor(ownerId, outfitId) ?: throw EntityNotFoundException()
        if (author == stylistId) throw AccessDeniedException("Cannot rate own outfit")
    }
}
