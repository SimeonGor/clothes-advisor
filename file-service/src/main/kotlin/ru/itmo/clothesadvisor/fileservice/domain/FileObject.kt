package ru.itmo.clothesadvisor.fileservice.domain

import java.time.Instant
import java.util.UUID

internal data class FileObject(
    val fileId: UUID,
    val objectKey: String,
    val contentType: String,
    val sizeBytes: Long,
    val createdAt: Instant,
)
