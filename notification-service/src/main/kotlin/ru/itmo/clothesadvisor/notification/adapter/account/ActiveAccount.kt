package ru.itmo.clothesadvisor.notification.adapter.account

import java.time.Duration
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.notification.application.port.AccountBlocked
import ru.itmo.clothesadvisor.notification.application.port.AccountNotFound
import ru.itmo.clothesadvisor.notification.application.port.AccountUnavailable
import ru.itmo.clothesadvisor.notification.application.port.Accounts
import tools.jackson.databind.JsonNode

@Component
internal class ActiveAccount(builder: WebClient.Builder, loadBalancer: ReactorLoadBalancerExchangeFilterFunction) : Accounts {
    private val client = builder.clone().baseUrl("http://account-service").filter(loadBalancer).build()

    override suspend fun requireActive(subject: Long): Long =
        client.get().uri("/internal/users/{id}", subject).exchangeToMono { response ->
            when (response.statusCode().value()) {
                200 -> response.bodyToMono(JsonNode::class.java)
                    .switchIfEmpty(Mono.error(unavailable())).map { user ->
                        val id = user.path("id")
                        if (!id.isIntegralNumber || !id.canConvertToLong() || id.longValue() != subject) throw unavailable()
                        when (user.path("status").asString("")) {
                            "ACTIVE" -> subject
                            "BLOCKED" -> throw AccountBlocked()
                            else -> throw unavailable()
                        }
                    }
                404 -> Mono.error(AccountNotFound())
                else -> Mono.error(unavailable())
            }
        }.timeout(Duration.ofSeconds(5))
            .onErrorMap({ it !is AccountBlocked && it !is AccountNotFound && it !is AccountUnavailable }) { unavailable() }
            .awaitSingle()

    private fun unavailable() = AccountUnavailable()
}
