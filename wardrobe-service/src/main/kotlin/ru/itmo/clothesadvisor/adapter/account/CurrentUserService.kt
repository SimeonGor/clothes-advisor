package ru.itmo.clothesadvisor.adapter.account

import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser

@Service
internal class CurrentUserService(private val accounts: BlockingAccountClient) {
    fun requireActive(id: Long): CurrentUser = accounts.getUser(id).toActiveCurrentUser(id)
}

internal fun AccountUserResponse.toActiveCurrentUser(id: Long): CurrentUser {
    ru.itmo.clothesadvisor.application.access.UserAccess.requireActive(status.name)
    return CurrentUser(id, login, role)
}
