package ru.itmo.clothesadvisor.configserver.adapter.filesystem

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import ru.itmo.clothesadvisor.configserver.application.ReconcileNativeConfiguration
import ru.itmo.clothesadvisor.observability.KafkaFailureDiagnostics

internal class NativeConfigRefresh(private val repository: Path, publish: (String) -> Unit) {
    private val logger = LoggerFactory.getLogger(javaClass)
    private val reconciliation = ReconcileNativeConfiguration(
        readFingerprint = ::readFingerprint,
        publishRefresh = publish,
        reportPublished = { service -> logger.info("Published configuration refresh for {}", service) },
        reportFailure = { service, stage, failure ->
            logger.warn(
                "Could not reconcile configuration service={} stage={}; will retry in 2s; reason={}",
                service, stage, KafkaFailureDiagnostics.describe(failure),
            )
        },
    )

    @Scheduled(fixedDelay = 2000)
    fun scan() = reconciliation.reconcile()

    private fun readFingerprint(service: String): Map<String, String> {
        val files = Files.list(repository.resolve(service)).use { paths ->
            paths.filter { it.fileName.toString().matches(configFile) }.toList()
        }
        return files.associate { file ->
            file.fileName.toString() to java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)),
            )
        }
    }

    private val configFile = Regex("""application(?:-[\w.-]+)?\.(?:ya?ml|properties)""")
}
