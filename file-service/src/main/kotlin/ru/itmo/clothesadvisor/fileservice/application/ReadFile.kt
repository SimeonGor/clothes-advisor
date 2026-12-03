package ru.itmo.clothesadvisor.fileservice.application

import java.util.UUID
import ru.itmo.clothesadvisor.fileservice.application.port.FileMetadata
import ru.itmo.clothesadvisor.fileservice.application.port.PhotoStorage
import ru.itmo.clothesadvisor.fileservice.application.port.StoredPhotoNotFoundException
import ru.itmo.clothesadvisor.fileservice.domain.FileObject

internal class ReadFile(private val files: FileMetadata, private val storage: PhotoStorage) {
    suspend fun read(fileId: UUID): StoredFile {
        val file = files.find(fileId) ?: throw StoredPhotoNotFoundException()
        return StoredFile(file, storage.get(file.objectKey, file.sizeBytes))
    }
}

internal class StoredFile(val metadata: FileObject, val bytes: ByteArray)
