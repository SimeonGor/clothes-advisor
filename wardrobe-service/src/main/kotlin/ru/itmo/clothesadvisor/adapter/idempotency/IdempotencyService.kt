package ru.itmo.clothesadvisor.adapter.idempotency

import java.nio.ByteBuffer
import java.security.MessageDigest
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation
import ru.itmo.clothesadvisor.adapter.persistence.idempotency.IdempotencyCommandRepository
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper
import ru.itmo.clothesadvisor.application.idempotency.*
import ru.itmo.clothesadvisor.application.port.idempotency.*

internal class IdempotencyException(val status: HttpStatus, val code: String) : RuntimeException(code)

@Service
internal class IdempotencyService(
    private val commands: IdempotencyCommandRepository,
    private val mapper: JsonMapper,
    transactionManager: PlatformTransactionManager,
) {
    private val transaction = TransactionTemplate(transactionManager)
    private val useCase = IdempotentCommands(object : CommandStore {
        override fun claim(actorId: Long, operation: String, key: String, fingerprint: String) = commands.claim(actorId, operation, key, fingerprint)?.id
        override fun find(actorId: Long, operation: String, key: String) = commands.findCommand(actorId, operation, key).let {
            StoredCommand(it.fingerprint, it.state, it.responseJson, it.responseStatus)
        }
        override fun succeed(id: Long, response: String, status: Int) = commands.succeed(id, response, status) == 1
        override fun fail(id: Long) { commands.fail(id) }
    }, object : CommandTransactions {
        override fun requireOutsideTransaction() {
            check(!TransactionSynchronizationManager.isActualTransactionActive()) { "Idempotent execution must start outside a transaction" }
        }
        override fun <T> execute(action: () -> T): T = transaction.execute { action() }
    }, mapper::writeValueAsString)

    fun <T : Any> execute(
        actorId: Long,
        operation: IdempotencyOperation,
        key: String?,
        payload: Any,
        responseType: TypeReference<T>,
        files: List<ByteArray> = emptyList(),
        responseStatus: Int = HttpStatus.CREATED.value(),
        action: (CommandCompletion) -> T,
    ): T {
        try {
            return useCase.execute(
                actorId, operation.name, key, { fingerprint(payload, files) }, responseStatus,
                { mapper.readValue(it, responseType) }, action,
            )
        } catch (failure: IdempotencyFailure) {
            throw IdempotencyException(HttpStatus.valueOf(failure.status), failure.code)
        }
    }

    private fun fingerprint(payload: Any, files: List<ByteArray>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        (listOf(mapper.writeValueAsBytes(payload)) + files).forEach { bytes ->
            digest.update(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(bytes.size.toLong()).array())
            digest.update(bytes)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
