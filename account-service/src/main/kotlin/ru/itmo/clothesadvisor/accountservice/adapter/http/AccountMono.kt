package ru.itmo.clothesadvisor.accountservice.adapter.http

import kotlinx.coroutines.reactor.mono
import org.springframework.dao.DuplicateKeyException
import org.springframework.dao.OptimisticLockingFailureException
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.accountservice.application.port.DuplicateLoginException
import ru.itmo.clothesadvisor.accountservice.application.port.UserVersionConflictException

internal fun <T : Any> accountMono(block: suspend () -> T?): Mono<T> = mono { block() }
    .onErrorMap(UserVersionConflictException::class.java) { OptimisticLockingFailureException(it.message ?: "") }
    .onErrorMap(DuplicateLoginException::class.java) { DuplicateKeyException("Login already exists") }
