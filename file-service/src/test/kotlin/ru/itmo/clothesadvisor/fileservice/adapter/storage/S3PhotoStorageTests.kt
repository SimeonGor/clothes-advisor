package ru.itmo.clothesadvisor.fileservice.adapter.storage

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import ch.qos.logback.core.AppenderBase
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.micrometer.context.ContextRegistry
import java.net.InetSocketAddress
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.assertj.core.api.Assertions.assertThat
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.reactor.asCoroutineDispatcher
import kotlinx.coroutines.reactor.mono
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mockito.mock
import org.mockito.Mockito.doAnswer
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.slf4j.LoggerFactory
import reactor.core.publisher.Hooks
import reactor.core.scheduler.Schedulers
import reactor.util.context.Context
import ru.itmo.clothesadvisor.fileservice.adapter.iam.IamTokenProvider
import ru.itmo.clothesadvisor.fileservice.adapter.iam.IamTokenUnavailableException
import ru.itmo.clothesadvisor.fileservice.config.S3Configuration
import ru.itmo.clothesadvisor.fileservice.config.S3Properties
import ru.itmo.clothesadvisor.fileservice.domain.MAX_PHOTO_BYTES
import ru.itmo.clothesadvisor.fileservice.application.port.PhotoStorageUnavailableException
import ru.itmo.clothesadvisor.fileservice.application.port.StoredPhotoNotFoundException

class S3PhotoStorageTests {
    private val executor = Executors.newCachedThreadPool()
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            this.executor = this@S3PhotoStorageTests.executor
            start()
        }
    private val http = S3Configuration().s3HttpClient()
    private val endpoint = "http://127.0.0.1:${server.address.port}"
    private val token = "synthetic-iam-token"
    private val tokenProvider = mock(IamTokenProvider::class.java)
    private val calls = AtomicInteger()
    private val logger = LoggerFactory.getLogger(S3PhotoStorage::class.java) as Logger
    private val originalLevel = logger.level
    private val logs = ListAppender<ILoggingEvent>().apply { start() }

    init {
        `when`(tokenProvider.accessToken()).thenReturn(token)
        logger.level = Level.DEBUG
        logger.addAppender(logs)
    }

    @AfterEach
    fun close() {
        server.stop(0)
        http.shutdownNow()
        executor.shutdownNow()
        logger.detachAppender(logs)
        logger.level = originalLevel
        logs.stop()
        assertThat(http.awaitTermination(Duration.ofSeconds(5))).isTrue()
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun `PUT and GET use IAM and preserve the object bytes and conditional create`() = runBlocking<Unit> {

        // given
        val requests = LinkedBlockingQueue<Request>()
        val photo = byteArrayOf(0, 1, 2, -1)
        val putToken = "synthetic-put-token"
        val getToken = "synthetic-get-token"
        `when`(tokenProvider.accessToken()).thenReturn(putToken, getToken)
        val storage = storage()
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            requests.add(
                Request(
                    exchange.requestMethod,
                    exchange.requestURI.rawPath,
                    exchange.requestHeaders.getFirst("Authorization"),
                    exchange.requestHeaders.getFirst("Content-Type"),
                    exchange.requestHeaders.getFirst("If-None-Match"),
                    exchange.requestBody.use { it.readAllBytes() },
                ),
            )
            exchange.responseHeaders.set("x-amz-request-id", "request-123")
            reply(exchange, 200, if (exchange.requestMethod == "GET") photo else ByteArray(0))
        }

        // when
        storage.put("photo-id", "image/png", photo)
        val downloadedBytes = storage.get("photo-id", photo.size.toLong())

        // then
        assertThat(downloadedBytes).containsExactly(*photo)
        val put = requests.remove()
        assertThat(put.method).isEqualTo("PUT")
        assertThat(put.path).isEqualTo("/test-bucket/photo-id")
        assertThat(put.authorization).isEqualTo("Bearer $putToken")
        assertThat(put.contentType).isEqualTo("image/png")
        assertThat(put.condition).isEqualTo("*")
        assertThat(put.body).containsExactly(*photo)
        val get = requests.remove()
        assertThat(get.method).isEqualTo("GET")
        assertThat(get.path).isEqualTo(put.path)
        assertThat(get.authorization).isEqualTo("Bearer $getToken")
        assertThat(get.condition).isNull()
        assertThat(get.body).isEmpty()
        assertThat(calls).hasValue(2)
        verify(tokenProvider, times(2)).accessToken()
        assertThat(logs.list).allSatisfy { event ->
            assertThat(event.level).isEqualTo(Level.DEBUG)
            assertThat(event.formattedMessage)
                .contains("status=200", "bytes=4", "requestId=request-123", "result=success")
            assertThat(event.formattedMessage)
                .doesNotContain(putToken, getToken, endpoint, "photo-id", "Authorization")
            assertThat(event.throwableProxy).isNull()
        }
    }

    @Test
    fun `object key stays in one encoded path segment`() = runBlocking<Unit> {

        // given
        val paths = LinkedBlockingQueue<String>()
        server.createContext("/") { exchange ->
            paths.add(exchange.requestURI.toASCIIString())
            reply(exchange, 200, byteArrayOf(1))
        }

        // when
        storage().get("//other-host/private?query#fragment% /..", 1)
        storage().get("..", 1)

        // then
        assertThat(paths.remove())
            .isEqualTo("/test-bucket/%2F%2Fother-host%2Fprivate%3Fquery%23fragment%25%20%2F..")
        assertThat(paths.remove()).isEqualTo("/test-bucket/%2E%2E")
    }

    @Test
    fun `unexpected HTTP statuses are sanitized and never retried`() = runBlocking<Unit> {

        // given
        var status = 401
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            exchange.requestBody.close()
            exchange.responseHeaders.set("x-amz-request-id", "bad<>/request-" + "x".repeat(200))
            reply(exchange, status, "private XML provider response".toByteArray())
        }
        for (code in listOf(201, 204, 206, 400, 401, 403, 404, 412, 429, 500, 503)) {

            // given: an unexpected status for this attempt
            status = code

            // when
            val downloadFailure = runCatching { storage().get("private-object-key", 3) }.exceptionOrNull()

            // then
            if (code == 404) assertNotFound(downloadFailure) else assertUnavailable(downloadFailure)

            // when
            val uploadFailure = runCatching {
                storage().put("private-object-key", "image/png", byteArrayOf(1, 2, 3))
            }.exceptionOrNull()

            // then
            assertUnavailable(uploadFailure)
        }
        assertThat(calls).hasValue(22)
        assertThat(logs.list).hasSize(22).allSatisfy { event ->
            assertThat(event.level).isEqualTo(Level.WARN)
            assertThat(event.formattedMessage)
                .contains("elapsedMs=", "status=", "requestId=bad___request-")
            val isMissingObject = event.formattedMessage.contains("operation=GET ") &&
                event.formattedMessage.contains("status=404 ")
            assertThat(event.formattedMessage)
                .contains(if (isMissingObject) "result=not_found" else "result=http_status")
            assertThat(event.formattedMessage)
                .doesNotContain(
                    token,
                    endpoint,
                    "private-object-key",
                    "private XML",
                    "Authorization",
                )
            assertThat(
                    event.formattedMessage.substringAfter("requestId=").substringBefore(" result="),
                )
                .hasSize(128)
            assertThat(event.throwableProxy).isNull()
        }
    }

    @Test
    fun `only a complete bounded GET 404 means that the object is missing`() = runBlocking<Unit> {

        // given
        var bytes = 0
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            exchange.responseHeaders.set("x-amz-request-id", "missing-request")
            reply(exchange, 404, ByteArray(bytes))
        }
        for (size in listOf(0, 65_536, 65_537)) {
            bytes = size

            // when
            val failure = runCatching { storage().get("private-key", 1) }.exceptionOrNull()

            // then
            val log = logs.list.last().formattedMessage
            assertThat(log).contains("status=404", "requestId=missing-request")
                .doesNotContain("private-key", token)
            if (size <= 65_536) {
                assertNotFound(failure)
                assertThat(log).contains("result=not_found")
            } else {
                assertUnavailable(failure)
                assertThat(log).contains("result=transport")
            }
        }
        assertThat(calls).hasValue(3)
    }

    @Test
    fun `truncated GET 404 is unavailable and retains the response diagnostics`() = runBlocking<Unit> {

        // given
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            exchange.responseHeaders.set("x-amz-request-id", "truncated-request")
            exchange.responseHeaders.set("Connection", "close")
            exchange.sendResponseHeaders(404, 8)
            exchange.responseBody.write(1)
            exchange.responseBody.flush()
            exchange.close()
        }

        // when
        val failure = runCatching { storage().get("private-key", 1) }.exceptionOrNull()

        // then
        assertUnavailable(failure)
        assertThat(calls).hasValue(1)
        assertThat(logs.list.single().formattedMessage)
            .contains("status=404", "requestId=truncated-request", "result=transport")
            .doesNotContain("private-key", token)
    }

    @Test
    fun `redirect is not followed and does not forward the bearer token`() = runBlocking<Unit> {

        // given
        val forwarded = AtomicInteger()
        server.createContext("/test-bucket/") { exchange ->
            calls.incrementAndGet()
            exchange.responseHeaders.set("Location", "$endpoint/redirect-target")
            reply(exchange, 307, ByteArray(0))
        }
        server.createContext("/redirect-target") { exchange ->
            forwarded.incrementAndGet()
            reply(exchange, 200, byteArrayOf(1))
        }

        // when
        val redirectedDownload = runCatching { storage().get("key", 1) }.exceptionOrNull()

        // then
        assertUnavailable(redirectedDownload)

        // when
        val redirectedUpload = runCatching { storage().put("key", "image/png", byteArrayOf(1)) }.exceptionOrNull()

        // then
        assertUnavailable(redirectedUpload)
        assertThat(calls).hasValue(2)
        assertThat(forwarded).hasValue(0)
    }

    @Test
    fun `GET rejects shorter and oversized bodies including chunked responses`() = runBlocking<Unit> {

        // given
        var body = byteArrayOf(1, 2)
        var chunked = false
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            exchange.sendResponseHeaders(200, if (chunked) 0 else body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        // when
        val shortBodyFailure = runCatching { storage().get("key", 3) }.exceptionOrNull()

        // then
        assertUnavailable(shortBodyFailure)

        // given: an oversized fixed-length body
        body = byteArrayOf(1, 2, 3, 4)

        // when
        val oversizedBodyFailure = runCatching { storage().get("key", 3) }.exceptionOrNull()

        // then
        assertUnavailable(oversizedBodyFailure)

        // given: an oversized chunked body
        chunked = true

        // when
        val chunkedBodyFailure = runCatching { storage().get("key", 3) }.exceptionOrNull()

        // then
        assertUnavailable(chunkedBodyFailure)
        assertThat(calls).hasValue(3)
    }

    @Test
    fun `invalid metadata and uploads fail before network`() = runBlocking<Unit> {

        // given
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            reply(exchange, 200, byteArrayOf(1))
        }
        for (size in listOf(-1L, 0L, MAX_PHOTO_BYTES + 1L, Long.MAX_VALUE)) {

            // when
            val invalidSizeFailure = runCatching { storage().get("key", size) }.exceptionOrNull()

            // then
            assertUnavailable(invalidSizeFailure)
        }

        // when
        val emptyUploadFailure = runCatching { storage().put("key", "image/png", ByteArray(0)) }.exceptionOrNull()

        // then
        assertUnavailable(emptyUploadFailure)

        // when
        val oversizedUploadFailure = runCatching {
            storage().put("key", "image/png", ByteArray(MAX_PHOTO_BYTES + 1))
        }.exceptionOrNull()

        // then
        assertUnavailable(oversizedUploadFailure)
        assertThat(calls).hasValue(0)
    }

    @Test
    fun `PUT and failed responses have bounded discarded bodies`() = runBlocking<Unit> {

        // given
        var status = 200
        server.createContext("/") { exchange ->
            exchange.requestBody.use { it.readAllBytes() }
            reply(exchange, status, ByteArray(65_537))
        }

        // when
        val oversizedPutResponse = runCatching {
            storage().put("key", "image/png", byteArrayOf(1))
        }.exceptionOrNull()

        // then
        assertUnavailable(oversizedPutResponse)

        // given: a failed response with an oversized body
        status = 500

        // when
        val oversizedErrorResponse = runCatching { storage().get("key", 1) }.exceptionOrNull()

        // then
        assertUnavailable(oversizedErrorResponse)
    }

    @Test
    fun `timeout includes delayed headers`() = runBlocking<Unit> {

        // given
        val release = CountDownLatch(1)
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            release.await(5, TimeUnit.SECONDS)
            exchange.close()
        }
        try {

            // when
            val timeoutFailure = runCatching { storage(Duration.ofMillis(300)).get("key", 1) }.exceptionOrNull()

            // then
            assertUnavailable(timeoutFailure)
            assertThat(calls).hasValue(1)
            assertThat(logs.list.single().formattedMessage).contains("result=timeout")
        } finally {
            release.countDown()
        }
    }

    @ParameterizedTest
    @ValueSource(ints = [200, 404])
    fun `timeout includes stalled response body and retains response diagnostics`(status: Int) = runBlocking<Unit> {

        // given
        val release = CountDownLatch(1)
        val headers = CountDownLatch(1)
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            exchange.responseHeaders.set("x-amz-request-id", "stalled-request")
            exchange.sendResponseHeaders(status, 0)
            exchange.responseBody.write(1)
            exchange.responseBody.flush()
            headers.countDown()
            release.await(5, TimeUnit.SECONDS)
            exchange.close()
        }
        try {
            val started = System.nanoTime()

            // when
            val timeoutFailure = runCatching { storage(Duration.ofMillis(500)).get("key", 2) }.exceptionOrNull()

            // then
            assertUnavailable(timeoutFailure)
            assertThat(Duration.ofNanos(System.nanoTime() - started))
                .isLessThan(Duration.ofSeconds(3))
            assertThat(headers.count).isZero()
            assertThat(calls).hasValue(1)
            assertThat(logs.list.single().formattedMessage)
                .contains("status=$status", "requestId=stalled-request", "result=timeout")
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `connection failures are sanitized`() = runBlocking<Unit> {
        // given
        server.stop(0)

        // when
        val connectionFailure = runCatching { storage().get("key", 1) }.exceptionOrNull()

        // then
        assertUnavailable(connectionFailure)
    }

    @ParameterizedTest
    @ValueSource(strings = ["PUT", "GET"])
    fun `subscriber cancellation interrupts S3 and cancels its active HTTP future`(method: String) {
        // given
        val started = CountDownLatch(1)
        val interrupted = LinkedBlockingQueue<Boolean>()
        val requestThreads = LinkedBlockingQueue<Thread>()
        val future = CompletableFuture<HttpResponse<ByteArray>>()
        val client = mock(HttpClient::class.java)
        doAnswer {
            started.countDown()
            future
        }.`when`(client).sendAsync(any(HttpRequest::class.java), any<HttpResponse.BodyHandler<ByteArray>>())
        `when`(tokenProvider.accessToken()).thenAnswer {
            requestThreads.add(Thread.currentThread())
            token
        }
        val appender = object : AppenderBase<ILoggingEvent>() {
            override fun append(event: ILoggingEvent) {
                if (event.formattedMessage.contains("result=interrupted")) {
                    interrupted.add(Thread.currentThread().isInterrupted)
                }
            }
        }.apply { start() }
        logger.addAppender(appender)
        val storage = S3PhotoStorage(client, S3Properties(endpoint, "test-bucket"), tokenProvider)
        val response = mono {
            if (method == "GET") storage.get("key", 1)
            else storage.put("key", "image/png", byteArrayOf(1))
        }
        val subscription = response.subscribe()
        try {
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue()

            // when
            subscription.dispose()

            // then
            assertThat(interrupted.poll(5, TimeUnit.SECONDS)).isTrue()
            assertThat(future.isCancelled).isTrue()
            assertThat(requestThreads.single().name).startsWith("boundedElastic-")
            verify(tokenProvider).accessToken()
        } finally {
            subscription.dispose()
            logger.detachAppender(appender)
            appender.stop()
        }
    }

    @Test
    fun `IAM and S3 retain subscriber context on bounded elastic from a nonblocking coroutine`() {
        // given
        val requestThreads = LinkedBlockingQueue<Thread>()
        val requestContexts = LinkedBlockingQueue<String>()
        val trace = ThreadLocal<String>()
        val contextKey = "photo-storage-test-trace"
        val registry = ContextRegistry.getInstance()
        val propagationEnabled = Hooks.isAutomaticContextPropagationEnabled()
        registry.registerThreadLocalAccessor(contextKey, trace)
        Hooks.enableAutomaticContextPropagation()
        `when`(tokenProvider.accessToken()).thenAnswer {
            requestThreads.add(Thread.currentThread())
            requestContexts.add(trace.get() ?: "missing")
            token
        }
        server.createContext("/") { exchange -> reply(exchange, 200, byteArrayOf(1)) }
        try {
            // when
            val bytes = mono(Schedulers.parallel().asCoroutineDispatcher()) {
                assertThat(Schedulers.isInNonBlockingThread()).isTrue()
                storage().get("key", 1)
            }.contextWrite(Context.of(contextKey, "synthetic-trace")).block(Duration.ofSeconds(5))

            // then
            assertThat(bytes).containsExactly(1)
            assertThat(requestThreads.single().name).startsWith("boundedElastic-")
            assertThat(requestContexts).containsExactly("synthetic-trace")
        } finally {
            if (!propagationEnabled) Hooks.disableAutomaticContextPropagation()
            registry.removeThreadLocalAccessor(contextKey)
        }
    }

    @Test
    fun `unavailable IAM prevents upload without leaking credentials`() = runBlocking<Unit> {

        // given
        `when`(tokenProvider.accessToken()).thenThrow(IamTokenUnavailableException())
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            reply(exchange, 200, ByteArray(0))
        }

        // when
        val failure = runCatching { storage().put("key", "image/png", byteArrayOf(1)) }.exceptionOrNull()

        // then
        assertUnavailable(failure)
        assertThat(calls).hasValue(0)
        assertThat(logs.list.single().throwableProxy).isNull()
    }

    private fun storage(timeout: Duration = Duration.ofSeconds(3)) =
        S3PhotoStorage(http, S3Properties(endpoint, "test-bucket"), tokenProvider, timeout)

    private fun assertUnavailable(failure: Throwable?) {
        assertThat(failure).isInstanceOfSatisfying(PhotoStorageUnavailableException::class.java) {
            assertThat(it.message).isNull()
            assertThat(it.cause).isNull()
        }
    }

    private fun reply(exchange: HttpExchange, status: Int, body: ByteArray) {
        exchange.sendResponseHeaders(
            status,
            if (body.isEmpty() || status == 204) -1 else body.size.toLong(),
        )
        exchange.responseBody.use { if (status != 204) it.write(body) }
    }

    private fun assertNotFound(failure: Throwable?) {
        assertThat(failure).isInstanceOfSatisfying(StoredPhotoNotFoundException::class.java) {
            assertThat(it.message).isNull()
            assertThat(it.cause).isNull()
        }
    }

    private data class Request(
        val method: String,
        val path: String,
        val authorization: String?,
        val contentType: String?,
        val condition: String?,
        val body: ByteArray,
    )
}
