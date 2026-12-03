package ru.itmo.clothesadvisor.adapter.http.preferences

import org.springframework.web.bind.annotation.RestController
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser

@RestController
internal class StylePreferencesController(private val preferences: ReactiveStylePreferencesService) : StylePreferencesApi {
    override fun get(user: CurrentUser) = preferences.get(user)

    override fun put(
        user: CurrentUser,
        request: PutStylePreferencesRequest,
    ) = preferences.put(user, request)
}
