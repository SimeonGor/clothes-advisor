package ru.itmo.clothesadvisor.fileservice.adapter.persistence

import java.util.UUID
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.stereotype.Repository
import ru.itmo.clothesadvisor.fileservice.application.port.FileMetadata
import ru.itmo.clothesadvisor.fileservice.domain.FileObject

@Repository
internal class R2dbcFileMetadata(private val repository: FileObjectRepository) : FileMetadata {
    override suspend fun exists(fileId: UUID): Boolean = repository.existsById(fileId).awaitSingle()

    override suspend fun insertIfAbsent(
        fileId: UUID,
        objectKey: String,
        contentType: String,
        sizeBytes: Long,
    ): FileObject? = repository.insert(fileId, objectKey, contentType, sizeBytes).awaitSingleOrNull()?.toDomain()

    override suspend fun find(fileId: UUID): FileObject? = repository.findById(fileId).awaitSingleOrNull()?.toDomain()
}
