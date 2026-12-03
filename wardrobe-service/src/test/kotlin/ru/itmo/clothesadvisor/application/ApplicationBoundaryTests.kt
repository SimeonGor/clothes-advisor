package ru.itmo.clothesadvisor.application

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import ru.itmo.clothesadvisor.application.ai.*
import ru.itmo.clothesadvisor.application.port.ai.*
import ru.itmo.clothesadvisor.application.port.wardrobe.*
import ru.itmo.clothesadvisor.application.wardrobe.*
import ru.itmo.clothesadvisor.domain.EntityNotFoundException

internal class ApplicationBoundaryTests {
    @Test
    fun `application imports no transport persistence or framework types`() {
        // given
        val source = Path.of("src/main/kotlin/ru/itmo/clothesadvisor/application")
        val forbidden = Regex("^import (org\\.springframework|jakarta\\.|reactor\\.|tools\\.jackson|com\\.fasterxml|ru\\.itmo\\.clothesadvisor\\.(adapter|config)\\.)", RegexOption.MULTILINE)

        // when
        val violations = Files.walk(source).use { paths ->
            paths.filter { it.toString().endsWith(".kt") }.filter { forbidden.containsMatchIn(Files.readString(it)) }.toList()
        }

        // then
        assertThat(violations).isEmpty()
    }

    @Test
    fun `domain imports no application adapters or framework types`() {
        // given
        val source = Path.of("src/main/kotlin/ru/itmo/clothesadvisor/domain")
        val forbidden = Regex("^import (org\\.springframework|jakarta\\.|reactor\\.|tools\\.jackson|com\\.fasterxml|ru\\.itmo\\.clothesadvisor\\.(application|adapter|config)\\.)", RegexOption.MULTILINE)

        // when
        val violations = Files.walk(source).use { paths ->
            paths.filter { it.toString().endsWith(".kt") }.filter { forbidden.containsMatchIn(Files.readString(it)) }.toList()
        }

        // then
        assertThat(violations).isEmpty()
    }

    @Test
    fun `item no-op still checks version and category without writing history`() {
        // given
        val store = mock(WardrobeItemsStore::class.java)
        val details = ItemDetails("shirt", 3, "blue", "cotton")
        val category = ItemCategory(3, "TOP", "Top")
        val previous = ItemSnapshot(11, 7, details, 2, Instant.EPOCH, Instant.EPOCH, category)
        `when`(store.find(7, 11)).thenReturn(previous)
        `when`(store.requireCategory(3)).thenReturn(category)
        val items = WardrobeItems(store)

        // when
        val result = items.update(7, 11, 2, details, availabilitySpecified = false)

        // then
        assertThat(result).isSameAs(previous)
        inOrder(store).apply {
            verify(store).find(7, 11)
            verify(store).requireCategory(3)
        }
        verifyNoMoreInteractions(store)
        assertThatThrownBy { items.update(7, 11, 1, details, false) }.isInstanceOf(VersionConflict::class.java)
        verify(store, times(1)).requireCategory(3)
    }

    @Test
    fun `changed item archives prior values only after successful update`() {
        // given
        val store = mock(WardrobeItemsStore::class.java)
        val category = ItemCategory(3, "TOP", "Top")
        val previous = ItemSnapshot(11, 7, ItemDetails("shirt", 3, "blue", "cotton"), 2, Instant.EPOCH, Instant.EPOCH, category)
        val details = previous.details.copy(color = "green")
        val saved = previous.copy(details = details, version = 3)
        `when`(store.find(7, 11)).thenReturn(previous)
        `when`(store.requireCategory(3)).thenReturn(category)
        `when`(store.update(previous, details, category)).thenReturn(saved)

        // when
        val result = WardrobeItems(store).update(7, 11, 2, details, true)

        // then
        assertThat(result).isEqualTo(saved)
        inOrder(store).apply {
            verify(store).find(7, 11)
            verify(store).requireCategory(3)
            verify(store).update(previous, details, category)
            verify(store).archive(previous)
        }
        verifyNoMoreInteractions(store)
    }

    @Test
    fun `AI source validation sorts locks and stops at first stale candidate`() {
        // given
        val calls = mutableListOf<String>()
        val store = object : JobInputStore {
            override fun sourceOutfitBelongsTo(ownerId: Long, id: Long): Boolean {
                calls += "source:$ownerId:$id"
                return true
            }
            override fun matchesCurrentPhoto(ownerId: Long, candidate: SelectionCandidate, requiredAvailability: String): Boolean {
                calls += "item:${candidate.itemId}:$requiredAvailability"
                return candidate.itemId != 2L
            }
        }
        fun candidate(id: Long) = SelectionCandidate(id, "shirt", "TOP", "Top", "blue", "cotton", id,
            UUID.randomUUID(), "image/png", 1)
        val input = AiJobInput("daily", 10, 1, SelectionInput(
            SelectionWeather(java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, "NONE", "None"),
            null, null, null, emptyList(), listOf(candidate(3), candidate(1), candidate(2))))
        val job = LockedJob(7, LocalDate.of(2026, 1, 1), "OUTFIT_REPLACEMENT", "QUEUED", input, false)

        // when
        val current = CurrentJobInput(store).current(job)

        // then
        assertThat(current).isFalse()
        assertThat(calls).containsExactly("source:7:10", "item:1:AVAILABLE", "item:2:AVAILABLE")
    }

    @Test
    fun `photo content is discarded when binding changes while external read is suspended`() {
        // given
        val original = StoredPhoto(UUID.randomUUID(), "image/png", 1)
        val replacement = original.copy(fileId = UUID.randomUUID())
        var current = original
        val metadata = mock(PhotoMetadata::class.java)
        `when`(metadata.snapshot(7, 11, 13)).thenAnswer {
            ItemPhoto(13, 11, current, Instant.EPOCH)
        }
        val contents = object : PhotoContents {
            override suspend fun get(photo: StoredPhoto): ByteArray {
                yield()
                current = replacement
                return byteArrayOf(1)
            }
            override fun inspect(files: List<ByteArray>, allowEmpty: Boolean) = error("not an upload")
            override suspend fun upload(photos: List<InspectedPhoto>) = error("not an upload")
        }

        // when / then
        assertThatThrownBy { runBlocking { ItemPhotos(metadata, contents).download(7, 11, 13) } }
            .isInstanceOf(EntityNotFoundException::class.java)
    }
}
