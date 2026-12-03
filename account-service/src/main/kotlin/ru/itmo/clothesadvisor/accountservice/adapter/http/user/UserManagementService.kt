package ru.itmo.clothesadvisor.accountservice.adapter.http.user

import org.springframework.stereotype.Service
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.accountservice.application.UserManagement
import ru.itmo.clothesadvisor.accountservice.adapter.http.accountMono

@Service
internal class UserManagementService(private val users: UserManagement) {
    fun create(actorId: Long, request: CreateUserRequest) =
        accountMono { users.create(actorId, request.login, request.password, request.role).toResponse() }
    fun setPassword(actorId: Long, id: Long, request: SetUserPasswordRequest) =
        accountMono { users.setPassword(actorId, id, request.version, request.password).toResponse() }
    fun bootstrap(login: String, password: String): Mono<Void> =
        accountMono { users.bootstrap(login, password) }.then().onErrorMap { BootstrapAdminException() }
}

internal typealias BootstrapAdminException = ru.itmo.clothesadvisor.accountservice.application.BootstrapAdminException
