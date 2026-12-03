package ru.itmo.clothesadvisor.fileservice.application

import java.util.UUID
import ru.itmo.clothesadvisor.fileservice.application.port.FileMetadata
import ru.itmo.clothesadvisor.fileservice.application.port.PhotoInspector
import ru.itmo.clothesadvisor.fileservice.application.port.PhotoStorage
import ru.itmo.clothesadvisor.fileservice.domain.FileObject
import ru.itmo.clothesadvisor.fileservice.domain.validatePhotoSize

internal class CreateFile(
    private val files: FileMetadata,
    private val inspector: PhotoInspector,
    private val storage: PhotoStorage,
) {
    suspend fun create(fileId: UUID, type: String, bytes: ByteArray): FileObject {
        if (files.exists(fileId)) throw FileAlreadyExistsException()
        validatePhotoSize(bytes)
        val contentType = inspector.inspect(bytes).contentType(type)
        val key = UUID.randomUUID().toString()
        storage.put(key, contentType, bytes)
        return files.insertIfAbsent(fileId, key, contentType, bytes.size.toLong())
            ?: throw FileAlreadyExistsException()
    }
}

internal class FileAlreadyExistsException : RuntimeException()
