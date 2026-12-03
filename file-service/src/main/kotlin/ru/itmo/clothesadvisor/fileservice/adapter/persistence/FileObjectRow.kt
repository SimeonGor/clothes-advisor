package ru.itmo.clothesadvisor.fileservice.adapter.persistence

import java.time.Instant
import java.util.UUID
import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import ru.itmo.clothesadvisor.fileservice.domain.FileObject

@Table("file_object")
internal data class FileObjectRow(
    @Id val fileId: UUID,
    val objectKey: String,
    val contentType: String,
    val sizeBytes: Long,
    val createdAt: Instant,
) {
    fun toDomain(): FileObject = FileObject(fileId, objectKey, contentType, sizeBytes, createdAt)
}
