package ru.itmo.clothesadvisor.accountservice.adapter.persistence

import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.mono
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.transaction.ReactiveTransaction
import org.springframework.transaction.ReactiveTransactionManager
import org.springframework.transaction.TransactionDefinition
import reactor.core.publisher.Mono
import reactor.test.StepVerifier
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class AccountTransactionsTests {
    private val events = mutableListOf<String>()
    private val rolledBack = CountDownLatch(1)
    private val transaction = mock(ReactiveTransaction::class.java)
    private val manager = object : ReactiveTransactionManager {
        override fun getReactiveTransaction(definition: TransactionDefinition?): Mono<ReactiveTransaction> = Mono.fromSupplier {
            events += if (definition?.isReadOnly == true) "read" else "write"
            transaction
        }
        override fun commit(transaction: ReactiveTransaction): Mono<Void> = Mono.fromRunnable { events += "commit" }
        override fun rollback(transaction: ReactiveTransaction): Mono<Void> = Mono.fromRunnable {
            events += "rollback"
            rolledBack.countDown()
        }
    }
    private val transactions = R2dbcAccountTransactions(manager)

    @Test
    fun `nullable refresh rejection still commits and retains subscriber context`() {
        // given / when
        val result = mono {
            transactions.write<String?> {
                val value = Mono.deferContextual { Mono.just(it.get<String>("request")) }.awaitSingle()
                events += value
                null
            }
        }.contextWrite { it.put("request", "request-context") }

        // then
        StepVerifier.create(result).verifyComplete()
        assertThat(events).containsExactly("write", "request-context", "commit")
    }

    @Test
    fun `failure rolls back and read operation uses read only transaction`() {
        // given / when
        val failed = mono { transactions.write<Unit> { throw IllegalStateException("failed") } }
        val read = mono { transactions.read { "value" } }

        // then
        StepVerifier.create(failed).expectError(IllegalStateException::class.java).verify()
        StepVerifier.create(read).expectNext("value").verifyComplete()
        assertThat(events).containsExactly("write", "rollback", "read", "commit")
    }

    @Test
    fun `subscriber cancellation rolls back suspended work`() {
        // given
        val entered = CountDownLatch(1)
        val result = mono {
            transactions.write {
                entered.countDown()
                Mono.never<String>().awaitSingle()
            }
        }

        // when
        StepVerifier.create(result).then {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()
        }.thenCancel().verify()

        // then
        assertThat(rolledBack.await(5, TimeUnit.SECONDS)).isTrue()
        assertThat(events).containsExactly("write", "rollback")
    }
}
