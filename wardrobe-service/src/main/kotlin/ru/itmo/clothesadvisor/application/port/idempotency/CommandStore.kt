package ru.itmo.clothesadvisor.application.port.idempotency

import ru.itmo.clothesadvisor.application.idempotency.StoredCommand

internal interface CommandStore {
    fun claim(actorId: Long, operation: String, key: String, fingerprint: String): Long?
    fun find(actorId: Long, operation: String, key: String): StoredCommand
    fun succeed(id: Long, response: String, status: Int): Boolean
    fun fail(id: Long)
}
