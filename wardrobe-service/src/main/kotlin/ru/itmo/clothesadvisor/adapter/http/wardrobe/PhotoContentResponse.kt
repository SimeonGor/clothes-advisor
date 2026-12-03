package ru.itmo.clothesadvisor.adapter.http.wardrobe

import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity

internal fun WardrobeItemPhotoContent.toPhotoContentResponse(): ResponseEntity<ByteArray> =
    ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(contentType))
        .cacheControl(CacheControl.noStore())
        .header("X-Content-Type-Options", "nosniff")
        .body(bytes)
