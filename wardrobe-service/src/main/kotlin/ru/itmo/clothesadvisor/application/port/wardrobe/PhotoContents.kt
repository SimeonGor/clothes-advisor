package ru.itmo.clothesadvisor.application.port.wardrobe

import ru.itmo.clothesadvisor.application.wardrobe.InspectedPhoto
import ru.itmo.clothesadvisor.application.wardrobe.StoredPhoto

internal interface PhotoContents {
    fun inspect(files: List<ByteArray>, allowEmpty: Boolean): List<InspectedPhoto>
    suspend fun upload(photos: List<InspectedPhoto>): List<StoredPhoto>
    suspend fun get(photo: StoredPhoto): ByteArray
}
