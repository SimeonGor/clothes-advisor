package ru.itmo.clothesadvisor.configserver.adapter.filesystem

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.slf4j.LoggerFactory
import ru.itmo.clothesadvisor.configserver.application.ReconcileNativeConfiguration

class NativeConfigRefreshTests {
    @TempDir lateinit var repository: Path

    @Test
    fun `reconciliation logs failed stage and safe cause without repository paths or payloads`() {
        // given
        val logger = LoggerFactory.getLogger(NativeConfigRefresh::class.java) as Logger
        val logs = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(logs)
        val secret = "Bearer secret-token https://photos/private?signature=secret data:image/jpeg;base64,private prompt"
        try {
            // when
            NativeConfigRefresh(repository) {}.scan()

            // then
            assertThat(logs.list).hasSize(2)
            assertThat(logs.list.map { it.formattedMessage }).allSatisfy {
                assertThat(it).contains("stage=read repository", "will retry in 2s", "NoSuchFileException", "file or directory missing")
                    .doesNotContain(repository.toString())
            }
            Files.createDirectory(repository.resolve("recommendation-service"))
            Files.createDirectory(repository.resolve("wardrobe-service"))
            logs.list.clear()

            // when
            NativeConfigRefresh(repository) { throw IllegalStateException(secret) }.scan()

            // then
            assertThat(logs.list).hasSize(2)
            assertThat(logs.list).allSatisfy {
                assertThat(it.formattedMessage).contains("stage=publish refresh", "IllegalStateException", "exception message withheld")
                    .doesNotContain(secret, "Bearer", "https://", "base64", "prompt")
                assertThat(it.throwableProxy).isNull()
            }
        } finally {
            logger.detachAppender(logs)
        }
    }

    @Test
    fun `startup and uncertain sends reconcile while unchanged files stay quiet`() {
        val recommendation = Files.createDirectory(repository.resolve("recommendation-service"))
        val wardrobe = Files.createDirectory(repository.resolve("wardrobe-service"))
        val file = Files.writeString(recommendation.resolve("application.yml"), "initial")
        Files.writeString(wardrobe.resolve("application-kafka.yml"), "unchanged")
        val sent = mutableListOf<String>()
        var fail = true
        val watcher = NativeConfigRefresh(repository) { service ->
            if (service == "recommendation-service" && fail) {
                fail = false
                error("Uncertain send")
            }
            sent.add(service)
        }

        watcher.scan()
        watcher.scan()
        watcher.scan()
        assertThat(sent).containsExactly("wardrobe-service", "recommendation-service")

        val replacement = Files.writeString(recommendation.resolve("edit.tmp"), "updated")
        watcher.scan()
        Files.move(replacement, file, ATOMIC_MOVE)
        watcher.scan()
        watcher.scan()
        assertThat(sent).containsExactly("wardrobe-service", "recommendation-service", "recommendation-service")

        Files.writeString(file, "initial")
        watcher.scan()
        Files.delete(file)
        watcher.scan()
        assertThat(sent.takeLast(2)).containsExactly("recommendation-service", "recommendation-service")
        assertThat(sent).hasSize(5)
    }

    @Test
    fun `read failures isolate services and recovering the published snapshot stays quiet`() {
        Files.createDirectory(repository.resolve("wardrobe-service"))
        val sent = mutableListOf<String>()
        val watcher = NativeConfigRefresh(repository) { sent.add(it) }

        watcher.scan()
        assertThat(sent).containsExactly("wardrobe-service")

        val recommendation = Files.createDirectory(repository.resolve("recommendation-service"))
        val file = Files.writeString(recommendation.resolve("application.yml"), "initial")
        watcher.scan()
        assertThat(sent).containsExactly("wardrobe-service", "recommendation-service")

        Files.delete(file)
        Files.delete(recommendation)
        watcher.scan()
        Files.createDirectory(recommendation)
        Files.writeString(file, "initial")
        watcher.scan()
        assertThat(sent).containsExactly("wardrobe-service", "recommendation-service")
    }

    @Test
    fun `failed publication of a changed snapshot retries without repeating successful services`() {
        val snapshots = mutableMapOf(
            "recommendation-service" to mapOf("application.yml" to "initial"),
            "wardrobe-service" to emptyMap(),
        )
        val sent = mutableListOf<String>()
        val failures = mutableListOf<Pair<String, String>>()
        var fail = false
        val reconciliation = ReconcileNativeConfiguration(
            readFingerprint = snapshots::getValue,
            publishRefresh = { service ->
                if (service == "recommendation-service" && fail) error("Uncertain send")
                sent.add(service)
            },
            reportPublished = {},
            reportFailure = { service, stage, _ -> failures.add(service to stage) },
        )
        reconciliation.reconcile()
        sent.clear()
        snapshots["recommendation-service"] = mapOf("application.yml" to "changed")
        snapshots["wardrobe-service"] = mapOf("application.yml" to "changed")
        fail = true

        reconciliation.reconcile()
        assertThat(sent).containsExactly("wardrobe-service")
        assertThat(failures).containsExactly("recommendation-service" to "publish refresh")

        fail = false
        reconciliation.reconcile()
        reconciliation.reconcile()
        assertThat(sent).containsExactly("wardrobe-service", "recommendation-service")
    }
}
