package ru.itmo.clothesadvisor.fileservice.application.port

import ru.itmo.clothesadvisor.fileservice.domain.PhotoDetails

internal interface PhotoInspector {
    suspend fun inspect(bytes: ByteArray): PhotoDetails
}
