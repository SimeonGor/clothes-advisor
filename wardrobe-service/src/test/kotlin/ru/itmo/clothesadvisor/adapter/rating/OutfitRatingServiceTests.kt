package ru.itmo.clothesadvisor.adapter.rating

import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import ru.itmo.clothesadvisor.adapter.account.BlockingAccountClient
import ru.itmo.clothesadvisor.adapter.http.rating.CreateRatingRequest
import ru.itmo.clothesadvisor.adapter.http.rating.RatingResponse
import ru.itmo.clothesadvisor.adapter.http.rating.UpdateRatingRequest
import ru.itmo.clothesadvisor.domain.AccessDeniedException
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.access.AccountUnavailableException
import ru.itmo.clothesadvisor.adapter.persistence.outfit.Outfit
import ru.itmo.clothesadvisor.domain.outfit.OutfitSource
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRating
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRatingHistory
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRatingId
import ru.itmo.clothesadvisor.adapter.http.rating.RatingVote
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitRepository
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRatingHistoryRepository
import ru.itmo.clothesadvisor.adapter.persistence.rating.OutfitRatingRepository

class OutfitRatingServiceTests {
    private val outfits = mock(OutfitRepository::class.java)
    private val access = mock(BlockingAccountClient::class.java)
    private val ratings = mock(OutfitRatingRepository::class.java)
    private val history = mock(OutfitRatingHistoryRepository::class.java)
    private val transactions = mock(PlatformTransactionManager::class.java)
    private val service = OutfitRatingService(outfits, access, ratings, history, mock(), transactions)
    private val storedAt = Instant.parse("2026-01-01T00:00:00Z")
    private val key = OutfitRatingId(11, 2)

    @BeforeEach
    fun prepareTransactions() {
        `when`(transactions.getTransaction(any())).thenAnswer { SimpleTransactionStatus() }
    }

    private fun outfit(author: Long = 1) =
        Outfit(1, author, OutfitSource.USER, "Daily", storedAt).apply { id = 11 }

    private fun allowRating() {
        `when`(outfits.findLockedByIdAndOwnerId(11, 1)).thenReturn(outfit())
    }

    @Test
    fun `duplicate creation uses insert conflict result without rating pre read`() {

        // given
        allowRating()
        `when`(history.maxVersion(11, 2)).thenReturn(3)

        // when
        val failure = catchThrowable {
            service.create(2, 1, 11, CreateRatingRequest(RatingVote.LIKE))
        }

        // then
        assertThat(failure).isInstanceOf(RatingConflictException::class.java)
        verify(ratings).insert(key, RatingVote.LIKE, 4)
        verify(ratings, never()).findById(key)
        inOrder(access, transactions, outfits).apply {
            verify(access).requireStylistAccess(2, 1)
            verify(transactions).getTransaction(any())
            verify(outfits).findLockedByIdAndOwnerId(11, 1)
        }
        verify(access).requireStylistAccess(2, 1)
    }

    @Test
    fun `recreated rating continues the historical version sequence`() {

        // given
        allowRating()
        `when`(history.maxVersion(11, 2)).thenReturn(4)
        `when`(ratings.insert(key, RatingVote.DISLIKE, 5))
            .thenReturn(OutfitRating(key, RatingVote.DISLIKE, storedAt, version = 5))

        // when
        val response = service.create(2, 1, 11, CreateRatingRequest(RatingVote.DISLIKE))

        // then
        assertThat(response).isEqualTo(RatingResponse(RatingVote.DISLIKE, 5))
    }

    @Test
    fun `author cannot write a rating`() {

        // given
        `when`(outfits.findLockedByIdAndOwnerId(11, 1)).thenReturn(outfit(2))

        // when
        val selfRating = catchThrowable {
            service.create(2, 1, 11, CreateRatingRequest(RatingVote.LIKE))
        }

        // then
        assertThat(selfRating).isInstanceOf(AccessDeniedException::class.java)
        verifyNoInteractions(ratings, history)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `account denial or outage prevents all rating mutations before transaction and lock`(unavailable: Boolean) {
        // given
        val denial = if (unavailable) AccountUnavailableException() else EntityNotFoundException()
        doThrow(denial).`when`(access).requireStylistAccess(2, 1)

        // when
        val failures =
            listOf(
                catchThrowable { service.create(2, 1, 11, CreateRatingRequest(RatingVote.LIKE)) },
                catchThrowable { service.update(2, 1, 11, UpdateRatingRequest(RatingVote.LIKE, 1)) },
                catchThrowable { service.withdraw(2, 1, 11, 1) },
            )

        // then
        failures.forEach { assertThat(it).isSameAs(denial) }
        verifyNoInteractions(transactions, outfits, ratings, history)
    }

    @Test
    fun `identical vote still advances once and archives exact previous state`() {

        // given
        allowRating()
        val original = OutfitRating(key, RatingVote.LIKE, storedAt, version = 3)
        val saved = OutfitRating(key, RatingVote.LIKE, storedAt, storedAt.plusSeconds(2), 4)
        `when`(ratings.findById(key)).thenReturn(original)
        `when`(ratings.update(any(OutfitRating::class.java) ?: original, org.mockito.Mockito.eq(3L))).thenAnswer {
            val changed = it.getArgument<OutfitRating>(0)
            assertThat(changed.id).isEqualTo(key)
            assertThat(changed.vote).isEqualTo(RatingVote.LIKE)
            assertThat(changed.version).isEqualTo(4)
            saved
        }
        var archived: OutfitRatingHistory? = null
        doAnswer {
                archived = it.getArgument(0)
                null
            }
            .`when`(history)
            .insert(any(OutfitRatingHistory::class.java) ?: OutfitRatingHistory(original))

        // when
        val response = service.update(2, 1, 11, UpdateRatingRequest(RatingVote.LIKE, 3))

        // then
        assertThat(response).isEqualTo(RatingResponse(RatingVote.LIKE, 4))
        assertThat(archived!!.id.version).isEqualTo(3)
        assertThat(archived!!.modifiedAt).isEqualTo(storedAt)
        assertThat(archived!!.vote).isEqualTo(RatingVote.LIKE)
    }

    @Test
    fun `stale withdrawal leaves current and history untouched`() {

        // given
        allowRating()
        val original = OutfitRating(key, RatingVote.LIKE, storedAt, version = 3)
        `when`(ratings.findById(key)).thenReturn(original)

        // when
        val failure = catchThrowable { service.withdraw(2, 1, 11, 2) }

        // then
        assertThat(failure).isInstanceOf(RatingConflictException::class.java)
        verify(ratings, never()).delete(original)
        verifyNoInteractions(history)
    }
}
