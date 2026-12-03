package ru.itmo.clothesadvisor.fileservice.application

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.UUID
import javax.imageio.ImageIO
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import kotlinx.coroutines.runBlocking
import ru.itmo.clothesadvisor.fileservice.application.port.FileMetadata
import ru.itmo.clothesadvisor.fileservice.application.port.PhotoInspector
import ru.itmo.clothesadvisor.fileservice.application.port.PhotoStorage
import ru.itmo.clothesadvisor.fileservice.domain.FileObject
import ru.itmo.clothesadvisor.fileservice.domain.InvalidPhotoException
import ru.itmo.clothesadvisor.fileservice.domain.PhotoDetails
import ru.itmo.clothesadvisor.fileservice.domain.PhotoFormat
import ru.itmo.clothesadvisor.fileservice.adapter.image.ImageIoPhotoInspector

class FilePhotoUseCaseTests {
    private val storage = mock(PhotoStorage::class.java)
    private val files = TestFileMetadata()
    private val create = CreateFile(files, ImageIoPhotoInspector(), storage)
    private val read = ReadFile(files, storage)

    @Test
    fun `PNG and JPEG upload unchanged with canonical MIME including the size limit`() = runBlocking<Unit> {
        // given
        val png = image("png")
        val jpeg = image("jpeg").copyOf(10_000_000)
        val expectedPng = png.clone()
        val expectedJpeg = jpeg.clone()

        // when
        val pngFile = create.create(UUID.randomUUID(), "image/png", png)
        val jpegFile = create.create(UUID.randomUUID(), "IMAGE/JPEG", jpeg)

        // then
        assertThat(pngFile.contentType).isEqualTo("image/png")
        assertThat(jpegFile.contentType).isEqualTo("image/jpeg")
        assertThat(pngFile.sizeBytes).isEqualTo(png.size.toLong())
        assertThat(jpegFile.sizeBytes).isEqualTo(jpeg.size.toLong())
        assertThat(pngFile.createdAt).isEqualTo(files.createdAt)
        assertThat(jpegFile.createdAt).isEqualTo(files.createdAt)
        assertThat(pngFile.objectKey).isNotEqualTo(jpegFile.objectKey)
        verify(storage).put(pngFile.objectKey, pngFile.contentType, expectedPng)
        verify(storage).put(jpegFile.objectKey, jpegFile.contentType, expectedJpeg)
        verifyNoMoreInteractions(storage)
    }

    @Test
    fun `invalid photos are rejected before storage or metadata insert`() = runBlocking<Unit> {
        // given
        val png = image("png")
        val invalidPhotos = listOf(
            "image/png" to ByteArray(0),
            "image/png" to byteArrayOf(1),
            "image/png" to png.copyOf(10_000_001),
            "image/png" to png.copyOf(8),
            "image/jpeg" to image("jpeg").copyOf(4),
            "image/png" to png.clone().apply { fill(0, 16, 20) }, // zero width in IHDR
            "image/png" to png.clone().apply { fill(0, 20, 24) }, // zero height in IHDR
            "image/gif" to image("gif"),
            "image/jpeg" to png,
            "image/png" to image("jpeg"),
            "application/octet-stream" to png,
            "" to png,
        )
        invalidPhotos.forEach { (type, bytes) ->
            // when
            val failure = runCatching { create.create(UUID.randomUUID(), type, bytes) }.exceptionOrNull()

            // then
            assertThat(failure).isInstanceOf(InvalidPhotoException::class.java)
        }
        verifyNoInteractions(storage)
        assertThat(files.insertCalls).isZero()
    }

    @Test
    fun `inspection precedes upload and metadata insert follows successful upload`() = runBlocking<Unit> {
        // given
        val bytes = byteArrayOf(1)
        val events = mutableListOf<String>()
        val inspector = object : PhotoInspector {
            override suspend fun inspect(bytes: ByteArray): PhotoDetails {
                events.add("inspect")
                return PhotoDetails(PhotoFormat.PNG, 2, 3)
            }
        }
        val blockingStorage = object : PhotoStorage {
            override suspend fun put(key: String, contentType: String, bytes: ByteArray) {
                assertThat(files.insertCalls).isZero()
                events.add("upload")
            }

            override suspend fun get(key: String, sizeBytes: Long): ByteArray = error("Unexpected read")
        }

        // when
        val result = CreateFile(files, inspector, blockingStorage)
            .create(UUID.randomUUID(), "image/png", bytes)

        // then
        assertThat(result).isEqualTo(files.attemptedInsert)
        assertThat(events).containsExactly("inspect", "upload")
        assertThat(files.insertCalls).isEqualTo(1)
    }

    @Test
    fun `read preserves metadata and bytes`() = runBlocking<Unit> {
        // given
        val bytes = byteArrayOf(1, 2, 3)
        val row = FileObject(UUID.randomUUID(), "legacy-key", "image/png", 3, files.createdAt)
        files.found = row
        doAnswer {
            bytes
        }.`when`(storage).get(row.objectKey, row.sizeBytes)

        // when
        val result = read.read(row.fileId)

        // then
        assertThat(result.metadata).isSameAs(row)
        assertThat(result.bytes).containsExactly(*bytes)
        verify(storage).get(row.objectKey, row.sizeBytes)
        verifyNoMoreInteractions(storage)
    }

    private fun image(format: String): ByteArray =
        ByteArrayOutputStream().use { output ->
            val image = BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB)
            check(ImageIO.write(image, format, output))
            output.toByteArray()
        }

    private class TestFileMetadata : FileMetadata {
        val createdAt = Instant.parse("2026-01-01T00:00:00Z")
        var insertCalls = 0
        var attemptedInsert: FileObject? = null
        var found: FileObject? = null

        override suspend fun exists(fileId: UUID): Boolean = false

        override suspend fun insertIfAbsent(
            fileId: UUID,
            objectKey: String,
            contentType: String,
            sizeBytes: Long,
        ): FileObject? {
            insertCalls++
            val row = FileObject(fileId, objectKey, contentType, sizeBytes, createdAt)
            attemptedInsert = row
            return row
        }

        override suspend fun find(fileId: UUID): FileObject? = found
    }
}
