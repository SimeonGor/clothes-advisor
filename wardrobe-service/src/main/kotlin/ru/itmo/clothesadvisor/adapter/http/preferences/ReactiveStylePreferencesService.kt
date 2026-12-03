package ru.itmo.clothesadvisor.adapter.http.preferences

import ru.itmo.clothesadvisor.adapter.preferences.StylePreferencesService

import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser
import ru.itmo.clothesadvisor.adapter.http.blockingCall

@Service
internal class ReactiveStylePreferencesService(private val preferences: StylePreferencesService) {
    fun get(user: CurrentUser) = blockingCall { preferences.get(user) }

    fun put(user: CurrentUser, request: PutStylePreferencesRequest) =
        blockingCall { preferences.put(user, request) }

    fun getForClient(stylistId: Long, ownerId: Long) =
        blockingCall { preferences.getForClient(stylistId, ownerId) }
}
