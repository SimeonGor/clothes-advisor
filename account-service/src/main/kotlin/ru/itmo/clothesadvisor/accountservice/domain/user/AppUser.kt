package ru.itmo.clothesadvisor.accountservice.domain.user

import java.beans.Transient
import java.time.Instant

internal enum class UserRole {
    USER,
    STYLIST,
    ADMIN,
}

internal enum class UserStatus {
    ACTIVE,
    BLOCKED,
}

internal class AppUser(
    val id: Long,
    val login: String,
    @get:Transient val passwordHash: String,
    val role: UserRole,
    val status: UserStatus,
    val version: Long,
    val createdAt: Instant,
    val modifiedAt: Instant,
)
