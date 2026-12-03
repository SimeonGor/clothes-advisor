package ru.itmo.clothesadvisor.application.port.preferences

import ru.itmo.clothesadvisor.application.preferences.PreferenceDetails
import ru.itmo.clothesadvisor.application.preferences.PreferenceSnapshot

internal interface PreferencesStore {
    fun find(ownerId: Long): PreferenceSnapshot?
    fun create(ownerId: Long, details: PreferenceDetails): PreferenceSnapshot?
    fun update(previous: PreferenceSnapshot, details: PreferenceDetails): PreferenceSnapshot?
    fun archive(previous: PreferenceSnapshot)
}
