package ru.itmo.clothesadvisor.adapter.http.preferences

import org.springframework.web.bind.annotation.RestController
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser

@RestController
internal class StylistStylePreferencesController(
    private val preferences: ReactiveStylePreferencesService,
) : StylistStylePreferencesApi {
    override fun get(
        user: CurrentUser,
        ownerId: Long,
    ) = preferences.getForClient(user.id, ownerId)
}
