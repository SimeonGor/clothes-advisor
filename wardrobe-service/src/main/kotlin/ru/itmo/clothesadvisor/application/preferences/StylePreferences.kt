package ru.itmo.clothesadvisor.application.preferences

import ru.itmo.clothesadvisor.application.port.preferences.PreferencesStore

import java.time.Instant
import ru.itmo.clothesadvisor.application.wardrobe.VersionConflict
import ru.itmo.clothesadvisor.domain.EntityNotFoundException

internal data class PreferenceDetails(val colors: String, val avoidances: String, val wishes: String)
internal data class PreferenceSnapshot(
    val ownerId: Long, val details: PreferenceDetails, val version: Long,
    val createdAt: Instant, val modifiedAt: Instant,
)

internal class StylePreferences(private val store: PreferencesStore) {
    fun get(ownerId: Long) = store.find(ownerId) ?: throw EntityNotFoundException()

    fun put(ownerId: Long, version: Long?, colors: String?, avoidances: String?, wishes: String?): PreferenceSnapshot {
        val details = PreferenceDetails(colors.orEmpty(), avoidances.orEmpty(), wishes.orEmpty())
        if (version == null) return store.create(ownerId, details) ?: throw conflict(ownerId)
        val previous = store.find(ownerId) ?: throw conflict(ownerId)
        if (previous.version != version) throw conflict(ownerId)
        if (previous.details == details) return previous
        val saved = store.update(previous, details) ?: throw conflict(ownerId)
        store.archive(previous)
        return saved
    }

    private fun conflict(ownerId: Long) = VersionConflict("Style preferences for $ownerId version conflict")
}
