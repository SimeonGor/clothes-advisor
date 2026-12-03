package ru.itmo.clothesadvisor.accountservice.adapter.observability

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.reactor.mono
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.observability.DurableTrace

// Capture the request's thread-local trace before switching to the coroutine dispatcher.
internal class AccessTrace(val parent: String?) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<AccessTrace>
}

internal fun accessMono(block: suspend () -> Unit): Mono<Void> = Mono.defer {
    mono(AccessTrace(DurableTrace.capture())) { block() }.then()
}
