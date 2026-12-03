package ru.itmo.clothesadvisor.recommendationservice.config

import java.nio.file.Files
import java.nio.file.Path
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.web.reactive.function.client.WebClient
import ru.itmo.clothesadvisor.recommendationservice.adapter.http.ExecutionInputs

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty("app.ai-worker.enabled", havingValue = "true")
internal class ExecutionInputConfiguration {
    @Bean
    fun executionInputs(
        builder: WebClient.Builder,
        discovery: ReactorLoadBalancerExchangeFilterFunction,
        @Value("\${app.ai-worker.file-password-file:/run/secrets/file-recommendation-password}") filePassword: String,
        @Value("\${app.ai-worker.validation-password-file:/run/secrets/ai-validation-password}") validationPassword: String,
    ): ExecutionInputs {
        fun client(service: String, path: String): WebClient {
            val password = try {
                Files.readString(Path.of(path)).removeSuffix("\n").removeSuffix("\r")
            } catch (_: Exception) {
                throw IllegalStateException("Cannot read AI worker service credential for $service")
            }
            require(password.isNotBlank()) { "Blank AI worker service credential for $service" }
            val encoded = HttpHeaders.encodeBasicAuth("recommendation-service", password, Charsets.UTF_8)
            return builder.clone().baseUrl("http://$service").filter(discovery)
                .defaultHeaders { it.setBasicAuth(encoded) }.build()
        }
        return ExecutionInputs(client("file-service", filePassword), client("wardrobe-service", validationPassword))
    }
}
