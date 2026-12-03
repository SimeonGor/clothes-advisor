package ru.itmo.clothesadvisor.adapter.persistence.rating

import ru.itmo.clothesadvisor.adapter.http.rating.RatingVote

import java.time.Instant
import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Embedded
import org.springframework.data.relational.core.mapping.Table

internal data class OutfitRatingId(
    val outfitId: Long,
    val stylistId: Long,
)

@Table("outfit_rating")
internal class OutfitRating(
    @Id @Embedded.Empty val id: OutfitRatingId,
    var vote: RatingVote,
    val createdAt: Instant,
    var modifiedAt: Instant = createdAt,
    var version: Long = 1,
)
