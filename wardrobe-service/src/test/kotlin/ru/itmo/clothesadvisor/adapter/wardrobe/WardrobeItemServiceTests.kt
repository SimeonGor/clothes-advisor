package ru.itmo.clothesadvisor.adapter.wardrobe

import jakarta.validation.ConstraintViolationException
import jakarta.validation.Validation
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.dao.OptimisticLockingFailureException
import ru.itmo.clothesadvisor.adapter.http.wardrobe.CreateWardrobeItemRequest
import ru.itmo.clothesadvisor.adapter.http.wardrobe.UpdateWardrobeItemRequest
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeCategory
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItem
import ru.itmo.clothesadvisor.domain.wardrobe.WardrobeItemAvailability
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemHistory
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemHistoryRepository
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemRepository

internal class WardrobeItemServiceTests {
    private val items = mock(WardrobeItemRepository::class.java)
    private val history = mock(WardrobeItemHistoryRepository::class.java)
    private val categories = mock(WardrobeCategoryService::class.java)
    private val validation = Validation.buildDefaultValidatorFactory()
    private val service =
        WardrobeItemService(items, history, categories, validation.validator)
    private val storedAt = Instant.parse("2026-01-01T00:00:00Z")
    private val category = WardrobeCategory("TOP", "Top").apply { id = 1 }

    private fun item() =
        WardrobeItem(1, category, "Shirt", "White", "Cotton", storedAt).apply { id = 9 }

    @AfterEach fun closeValidation() = validation.close()

    @Test
    fun `invalid text is rejected before persistence`() {
        for (request in
            listOf(
                CreateWardrobeItemRequest("x".repeat(301), 1, "White", "Cotton"),
                CreateWardrobeItemRequest("Shirt", 1, "x".repeat(101), "Cotton"),
                CreateWardrobeItemRequest("Shirt", 1, "White", "x".repeat(101)),
                CreateWardrobeItemRequest("Shirt", 1, " ", "Cotton"),
            )) {

            // given: a request with an invalid text field

            // when
            val failure = catchThrowable { service.create(1, request) }

            // then
            assertThat(failure).isInstanceOf(ConstraintViolationException::class.java)
        }
        verifyNoInteractions(items, history, categories)
    }

    @Test
    fun `unchanged update skips write but checks expected version first`() {

        // given
        val row = item().apply { availability = WardrobeItemAvailability.STORED }
        `when`(items.findByIdAndOwnerId(9, 1)).thenReturn(row)
        `when`(categories.getById(1)).thenReturn(category)
        val request = UpdateWardrobeItemRequest(1, "Shirt", 1, "White", "Cotton")

        // when
        val unchanged = service.update(1, 9, request)

        // then
        assertThat(unchanged.version).isEqualTo(1)
        assertThat(unchanged.availability).isEqualTo(WardrobeItemAvailability.STORED)

        // when
        val stale = catchThrowable {
            service.update(1, 9, UpdateWardrobeItemRequest(2, "Shirt", 1, "White", "Cotton"))
        }

        // then
        assertThat(stale).isInstanceOf(OptimisticLockingFailureException::class.java)
        verify(items, never()).update(row)
        verifyNoInteractions(history)
    }

    @Test
    fun `update uses stored timestamps and archives exact previous contents`() {

        // given
        val row = item().apply { availability = WardrobeItemAvailability.IN_LAUNDRY }
        val saved =
            item().apply {
                replace(category, "Jacket", "Blue", "Wool")
                version = 2
                modifiedAt = storedAt.plusSeconds(10)
                availability = WardrobeItemAvailability.IN_LAUNDRY
            }
        `when`(items.findByIdAndOwnerId(9, 1)).thenReturn(row)
        `when`(categories.getById(1)).thenReturn(category)
        `when`(items.update(any(WardrobeItem::class.java) ?: row)).thenAnswer {
            val changed = it.getArgument<WardrobeItem>(0)
            assertThat(changed.name).isEqualTo("Jacket")
            assertThat(changed.color).isEqualTo("Blue")
            assertThat(changed.material).isEqualTo("Wool")
            assertThat(changed.version).isEqualTo(1)
            assertThat(changed.availability).isEqualTo(WardrobeItemAvailability.IN_LAUNDRY)
            saved
        }
        var archived: WardrobeItemHistory? = null
        doAnswer {
                archived = it.getArgument(0)
                null
            }
            .`when`(history)
            .insert(any(WardrobeItemHistory::class.java) ?: WardrobeItemHistory(row))

        // when
        val response =
            service.update(1, 9, UpdateWardrobeItemRequest(1, "Jacket", 1, "Blue", "Wool"))

        // then
        assertThat(response.modifiedAt).isEqualTo(saved.modifiedAt)
        assertThat(response.createdAt).isEqualTo(storedAt)
        assertThat(archived!!.name).isEqualTo("Shirt")
        assertThat(archived!!.modifiedAt).isEqualTo(storedAt)
        assertThat(archived!!.id.version).isEqualTo(1)
        assertThat(archived!!.availability).isEqualTo(WardrobeItemAvailability.IN_LAUNDRY)
        assertThat(row.availability).isEqualTo(WardrobeItemAvailability.IN_LAUNDRY)
        assertThat(response.availability).isEqualTo(WardrobeItemAvailability.IN_LAUNDRY)
    }

    @ParameterizedTest
    @EnumSource(WardrobeItemAvailability::class)
    fun `availability update archives previous state and same state is a no-op`(availability: WardrobeItemAvailability) {
        // given
        val row = item().apply {
            this.availability = if (availability == WardrobeItemAvailability.AVAILABLE)
                WardrobeItemAvailability.STORED else WardrobeItemAvailability.AVAILABLE
        }
        val previousAvailability = row.availability
        `when`(items.findByIdAndOwnerId(9, 1)).thenReturn(row)
        `when`(categories.getById(1)).thenReturn(category)
        `when`(items.update(any(WardrobeItem::class.java) ?: row)).thenAnswer {
            val changed = it.getArgument<WardrobeItem>(0)
            assertThat(changed.availability).isEqualTo(availability)
            assertThat(changed.version).isEqualTo(1)
            val saved = item().apply {
                this.availability = availability
                version = 2
                modifiedAt = storedAt.plusSeconds(10)
            }
            `when`(items.findByIdAndOwnerId(9, 1)).thenReturn(saved)
            saved
        }

        // when
        val response = service.update(1, 9, UpdateWardrobeItemRequest(1, "Shirt", 1, "White", "Cotton", availability))
        val unchanged = service.update(1, 9, UpdateWardrobeItemRequest(2, "Shirt", 1, "White", "Cotton", availability))
        val stale = catchThrowable {
            service.update(1, 9, UpdateWardrobeItemRequest(1, "Shirt", 1, "White", "Cotton", availability))
        }

        // then
        assertThat(response.version).isEqualTo(2)
        assertThat(response.availability).isEqualTo(availability)
        assertThat(response.modifiedAt).isEqualTo(storedAt.plusSeconds(10))
        assertThat(unchanged).isEqualTo(response)
        assertThat(stale).isInstanceOf(OptimisticLockingFailureException::class.java)
        verify(items).update(any(WardrobeItem::class.java) ?: row)
        val archived = ArgumentCaptor.forClass(WardrobeItemHistory::class.java)
        verify(history).insert(archived.capture() ?: WardrobeItemHistory(row))
        assertThat(archived.value.availability).isEqualTo(previousAvailability)
        assertThat(archived.value.id.version).isEqualTo(1)
        assertThat(archived.value.modifiedAt).isEqualTo(storedAt)
    }

    @Test
    fun `delete archives final unavailable state`() {
        // given
        val row = item().apply { availability = WardrobeItemAvailability.STORED }
        `when`(items.findByIdAndOwnerId(9, 1)).thenReturn(row)

        // when
        service.delete(1, 9, 1)

        // then
        val archived = ArgumentCaptor.forClass(WardrobeItemHistory::class.java)
        verify(history).insert(archived.capture() ?: WardrobeItemHistory(row))
        assertThat(archived.value.availability).isEqualTo(WardrobeItemAvailability.STORED)
        assertThat(archived.value.modifiedAt).isEqualTo(storedAt)
        val deleted = ArgumentCaptor.forClass(WardrobeItem::class.java)
        verify(items).delete(deleted.capture() ?: row)
        assertThat(deleted.value).usingRecursiveComparison().isEqualTo(row)
    }

    @Test
    fun `stale SQL delete fails without archiving final state`() {

        // given
        val row = item()
        `when`(items.findByIdAndOwnerId(9, 1)).thenReturn(row)
        doThrow(OptimisticLockingFailureException("conflict")).`when`(items).delete(any(WardrobeItem::class.java) ?: row)

        // when
        val failure = catchThrowable { service.delete(1, 9, 1) }

        // then
        assertThat(failure).isInstanceOf(OptimisticLockingFailureException::class.java)
        val deleted = ArgumentCaptor.forClass(WardrobeItem::class.java)
        verify(items).delete(deleted.capture() ?: row)
        assertThat(deleted.value).usingRecursiveComparison().isEqualTo(row)
        verifyNoInteractions(history)
    }
}
