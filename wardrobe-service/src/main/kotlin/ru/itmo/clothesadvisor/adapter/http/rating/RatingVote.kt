package ru.itmo.clothesadvisor.adapter.http.rating

import com.fasterxml.jackson.annotation.JsonCreator

internal enum class RatingVote {
    LIKE,
    DISLIKE;

    companion object {
        @JvmStatic @JsonCreator fun fromValue(value: String): RatingVote = valueOf(value)
    }
}
