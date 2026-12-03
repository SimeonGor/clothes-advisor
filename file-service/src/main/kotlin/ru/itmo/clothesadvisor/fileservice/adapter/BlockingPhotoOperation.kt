package ru.itmo.clothesadvisor.fileservice.adapter

import kotlinx.coroutines.reactor.awaitSingle
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers

internal suspend fun <T : Any> blockingPhotoOperation(operation: () -> T): T =
    Mono.fromCallable(operation).subscribeOn(Schedulers.boundedElastic()).awaitSingle()
