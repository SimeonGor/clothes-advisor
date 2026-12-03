package ru.itmo.clothesadvisor.recommendationservice

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import ru.itmo.clothesadvisor.recommendationservice.adapter.ai.OpenAiSelectionClient
import ru.itmo.clothesadvisor.recommendationservice.application.port.SelectItems

@TestConfiguration(proxyBeanMethods = false)
class TransportTestConfiguration {
    @Bean("syncSelectionProvider")
    fun transport(client: OpenAiSelectionClient) = SelectItems(client::select)
}
