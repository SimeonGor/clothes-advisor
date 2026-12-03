package ru.itmo.clothesadvisor.application.port.rating

import ru.itmo.clothesadvisor.application.rating.RatingSnapshot

internal interface RatingsStore {
    fun lockOutfitAuthor(ownerId: Long, outfitId: Long): Long?
    fun lastVersion(outfitId: Long, stylistId: Long): Long?
    fun find(outfitId: Long, stylistId: Long): RatingSnapshot?
    fun insert(outfitId: Long, stylistId: Long, vote: String, version: Long): RatingSnapshot?
    fun update(rating: RatingSnapshot, previousVersion: Long): RatingSnapshot
    fun delete(rating: RatingSnapshot)
    fun archive(rating: RatingSnapshot)
    fun publish(type: String, outfitId: Long, ownerId: Long)
}
