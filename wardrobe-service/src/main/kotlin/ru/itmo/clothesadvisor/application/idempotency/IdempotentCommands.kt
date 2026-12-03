package ru.itmo.clothesadvisor.application.idempotency

import ru.itmo.clothesadvisor.application.port.idempotency.CommandStore

internal data class StoredCommand(val fingerprint: String, val state: String, val response: String?, val status: Int?)
internal class IdempotencyFailure(val status: Int, val code: String) : RuntimeException(code)
internal interface CommandTransactions {
    fun requireOutsideTransaction()
    fun <T> execute(action: () -> T): T
}
internal interface CommandCompletion {
    fun <T : Any> commit(save: () -> T): T
}

internal class IdempotentCommands(
    private val store: CommandStore,
    private val transactions: CommandTransactions,
    private val encode: (Any) -> String,
) {
    fun <T : Any> execute(actorId: Long, operation: String, key: String?, fingerprint: () -> String,
                         responseStatus: Int, decode: (String) -> T, action: (CommandCompletion) -> T): T {
        if (key == null) return action(Completion(null, responseStatus))
        if (key.isEmpty() || key.length > 255 || key.any { it.code !in 32..126 }) {
            throw IdempotencyFailure(400, "invalid_idempotency_key")
        }
        transactions.requireOutsideTransaction()
        val digest = fingerprint()
        val claimed = transactions.execute { store.claim(actorId, operation, key, digest) }
        if (claimed == null) {
            val existing = store.find(actorId, operation, key)
            if (existing.fingerprint != digest) conflict("idempotency_key_reused")
            when (existing.state) {
                "SUCCEEDED" -> {
                    if (existing.status != responseStatus) conflict("idempotency_api_version_conflict")
                    return decode(requireNotNull(existing.response))
                }
                "FAILED" -> conflict("idempotency_failed")
                else -> conflict("idempotency_in_progress")
            }
        }
        val completion = Completion(claimed, responseStatus)
        try {
            val result = action(completion)
            check(completion.completed) { "Idempotent action did not commit a result" }
            return result
        } catch (failure: Throwable) {
            try { transactions.execute { store.fail(claimed) } } catch (recordingFailure: Throwable) {
                failure.addSuppressed(recordingFailure)
            }
            throw failure
        }
    }
    private fun conflict(code: String): Nothing = throw IdempotencyFailure(409, code)
    private inner class Completion(private val id: Long?, private val status: Int) : CommandCompletion {
        var completed = false
            private set
        override fun <T : Any> commit(save: () -> T): T {
            check(!completed) { "Result already committed" }
            if (id == null) return save()
            val result = transactions.execute {
                val saved = save()
                check(store.succeed(id, encode(saved), status))
                saved
            }
            completed = true
            return result
        }
    }
}
