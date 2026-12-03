package ru.itmo.clothesadvisor.accountservice.adapter.http.user

import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.accountservice.application.AdminUsers
import ru.itmo.clothesadvisor.accountservice.domain.user.AppUser
import ru.itmo.clothesadvisor.accountservice.adapter.http.accountMono

@Service
internal class AdminUserService(private val users: AdminUsers) {
    fun list(page: PageRequest): Mono<Page<AdminUserResponse>> = accountMono {
        val result = users.list(page.pageSize, page.offset.toInt())
        PageImpl(result.content.map { it.toResponse() }, page, result.total)
    }

    fun get(id: Long) = accountMono { users.get(id).toResponse() }

    fun update(actorId: Long, id: Long, request: UpdateUserRoleAndStatusRequest) = accountMono {
        users.update(actorId, id, request.version, request.role, request.status).toResponse()
    }
}

internal fun AppUser.toResponse() = AdminUserResponse(id, login, role, status, version, createdAt, modifiedAt)
internal typealias AdminUserConflictException = ru.itmo.clothesadvisor.accountservice.application.AdminUserConflictException
