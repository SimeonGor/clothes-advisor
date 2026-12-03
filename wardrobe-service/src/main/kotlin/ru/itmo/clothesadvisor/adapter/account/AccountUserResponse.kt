package ru.itmo.clothesadvisor.adapter.account


internal data class AccountUserResponse(
    val id: Long,
    val login: String,
    val role: UserRole,
    val status: UserStatus,
)
