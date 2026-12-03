package ru.itmo.clothesadvisor.accountservice.adapter.http.internalapi

import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus

internal data class InternalUserResponse(
    val id: Long,
    val login: String,
    val role: UserRole,
    val status: UserStatus,
)
