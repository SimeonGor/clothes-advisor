package ru.itmo.clothesadvisor.fileservice.application.port

internal interface PhotoStorage {
    suspend fun put(key: String, contentType: String, bytes: ByteArray)

    suspend fun get(key: String, sizeBytes: Long): ByteArray
}

internal class PhotoStorageUnavailableException : RuntimeException(null, null)

internal class StoredPhotoNotFoundException : RuntimeException(null, null)
