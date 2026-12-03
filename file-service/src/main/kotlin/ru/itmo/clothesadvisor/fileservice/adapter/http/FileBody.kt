package ru.itmo.clothesadvisor.fileservice.adapter.http

import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DataBufferLimitException
import org.springframework.core.io.buffer.DataBufferUtils
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.publisher.Operators
import ru.itmo.clothesadvisor.fileservice.domain.InvalidPhotoException
import ru.itmo.clothesadvisor.fileservice.domain.MAX_PHOTO_BYTES

internal fun readFileBody(body: Flux<DataBuffer>): Mono<ByteArray> =
    DataBufferUtils.join(body, MAX_PHOTO_BYTES)
        .map { buffer ->
            try {
                if (buffer.readableByteCount() == 0) throw InvalidPhotoException()
                ByteArray(buffer.readableByteCount()).also { buffer.read(it) }
            } finally {
                DataBufferUtils.release(buffer)
            }
        }
        .switchIfEmpty(Mono.error(InvalidPhotoException()))
        .onErrorMap(DataBufferLimitException::class.java) { InvalidPhotoException() }
        // join installs the release hook for request buffers. A response writer's discard hook
        // would release the same chunk again while Reactor Netty still owns a reference.
        .contextWrite { context -> Operators.enableOnDiscard(context) {} }
