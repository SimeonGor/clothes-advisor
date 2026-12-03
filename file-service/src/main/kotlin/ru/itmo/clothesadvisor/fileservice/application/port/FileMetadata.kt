package ru.itmo.clothesadvisor.fileservice.application.port

import java.util.UUID
import ru.itmo.clothesadvisor.fileservice.domain.FileObject

internal interface FileMetadata {
    suspend fun exists(fileId: UUID): Boolean

    // A null result means another request has already inserted this ID.
    suspend fun insertIfAbsent(fileId: UUID, objectKey: String, contentType: String, sizeBytes: Long): FileObject?

    suspend fun find(fileId: UUID): FileObject?
}
