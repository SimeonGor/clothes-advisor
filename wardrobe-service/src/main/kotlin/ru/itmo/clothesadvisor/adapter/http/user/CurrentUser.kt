package ru.itmo.clothesadvisor.adapter.http.user

import ru.itmo.clothesadvisor.adapter.account.UserRole

internal data class CurrentUser(val id: Long, val login: String, val role: UserRole)
