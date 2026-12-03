package ru.itmo.clothesadvisor.accountservice.adapter.persistence.user

import java.time.Instant
import org.springframework.data.annotation.Id
import org.springframework.data.annotation.PersistenceCreator
import org.springframework.data.relational.core.mapping.Embedded
import org.springframework.data.relational.core.mapping.Table
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus

internal data class AppUserHistoryId(val userId: Long, val version: Long)

@Table("app_user_history")
internal class AppUserHistory
@PersistenceCreator
constructor(
    @Id @Embedded.Empty val id: AppUserHistoryId,
    val login: String,
    val role: UserRole,
    val status: UserStatus,
    val modifiedAt: Instant,
) {
    constructor(user: AppUser) : this(
        AppUserHistoryId(user.id, user.version),
        user.login,
        user.role,
        user.status,
        user.modifiedAt,
    )
}
