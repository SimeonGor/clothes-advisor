package ru.itmo.clothesadvisor.accountservice.domain.auth

import java.time.Instant
import java.util.UUID

internal class AuthSession(
    val id: UUID,
    val userId: Long,
    val expiresAt: Instant,
    val createdAt: Instant,
    val revokedAt: Instant?,
)

internal class RefreshTokenState(
    val sessionId: UUID,
    val userId: Long,
    val expiresAt: Instant,
    val revokedAt: Instant?,
    val usedAt: Instant?,
)
