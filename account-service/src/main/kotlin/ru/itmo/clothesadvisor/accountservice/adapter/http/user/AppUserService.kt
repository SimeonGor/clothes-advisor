package ru.itmo.clothesadvisor.accountservice.adapter.http.user

import org.springframework.stereotype.Service
import ru.itmo.clothesadvisor.accountservice.application.AppUsers
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus
import ru.itmo.clothesadvisor.accountservice.adapter.http.accountMono

@Service
internal class AppUserService(private val users: AppUsers) {
    fun create(login: String, passwordHash: String, role: UserRole, status: UserStatus = UserStatus.ACTIVE) =
        accountMono { users.create(login, passwordHash, role, status) }
    fun findById(id: Long) = accountMono { users.findById(id) }
    fun findByLogin(login: String) = accountMono { users.findByLogin(login) }
    fun changePassword(id: Long, expectedVersion: Long, passwordHash: String) =
        accountMono { users.changePassword(id, expectedVersion, passwordHash) }
    fun changeRoleAndStatus(id: Long, expectedVersion: Long, role: UserRole, status: UserStatus) =
        accountMono { users.changeRoleAndStatus(id, expectedVersion, role, status) }
}
