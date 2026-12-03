package ru.itmo.clothesadvisor.recommendationservice.adapter.http

import java.time.Duration
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DataBufferUtils
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.recommendationservice.domain.CandidateSnapshot
import ru.itmo.clothesadvisor.recommendationservice.application.Execution

internal typealias PreparationFailure = ru.itmo.clothesadvisor.recommendationservice.application.PreparationFailure
internal typealias TemporaryDependencyFailure = ru.itmo.clothesadvisor.recommendationservice.application.TemporaryDependencyFailure

internal class ExecutionInputs(private val files: WebClient, private val wardrobe: WebClient) {
    fun photo(candidate: CandidateSnapshot): ByteArray =
        files.get().uri("/api/files/{id}", candidate.fileId).exchangeToMono { response ->
            if (response.statusCode().value() == 404) return@exchangeToMono reject(response, PreparationFailure("source_changed"))
            if (response.statusCode().value() != 200) return@exchangeToMono reject(response, TemporaryDependencyFailure())
            if (response.headers().contentType().orElse(null)?.toString() != candidate.contentType ||
                response.headers().contentLength().orElse(-1L) != candidate.sizeBytes
            ) return@exchangeToMono reject(response, PreparationFailure("source_changed"))

            DataBufferUtils.join(response.bodyToFlux(DataBuffer::class.java), candidate.sizeBytes.toInt())
                .map { buffer ->
                    try {
                        if (buffer.readableByteCount().toLong() != candidate.sizeBytes) throw TemporaryDependencyFailure()
                        ByteArray(buffer.readableByteCount()).also { buffer.read(it) }
                    } finally { DataBufferUtils.release(buffer) }
                }.switchIfEmpty(Mono.error(TemporaryDependencyFailure()))
        }.asDependency().block()!!

    fun validate(job: Execution) {
        wardrobe.post().uri("/internal/ai-jobs/{id}/validate-input", job.id)
            .contentType(MediaType.APPLICATION_JSON).bodyValue(mapOf("requestMonth" to job.month.toString()))
            .exchangeToMono { response ->
                when (response.statusCode().value()) {
                    204 -> Mono.just(true)
                    403 -> reject(response, PreparationFailure("access_revoked"))
                    404, 409 -> reject(response, PreparationFailure("source_changed"))
                    else -> reject(response, TemporaryDependencyFailure())
                }
            }.asDependency().block()
    }

    private fun <T : Any> reject(response: ClientResponse, failure: RuntimeException): Mono<T> =
        response.bodyToFlux(DataBuffer::class.java).take(0, false).then(Mono.error(failure))

    private fun <T : Any> Mono<T>.asDependency(): Mono<T> = timeout(Duration.ofSeconds(10))
        .onErrorMap({ it !is PreparationFailure && it !is TemporaryDependencyFailure }) { TemporaryDependencyFailure() }
}
