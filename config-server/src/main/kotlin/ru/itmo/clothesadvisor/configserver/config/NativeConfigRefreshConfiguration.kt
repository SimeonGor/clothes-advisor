package ru.itmo.clothesadvisor.configserver.config

import java.nio.file.Path
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.cloud.bus.BusConstants
import org.springframework.cloud.bus.ServiceMatcher
import org.springframework.cloud.bus.event.Destination
import org.springframework.cloud.bus.event.RefreshRemoteApplicationEvent
import org.springframework.cloud.stream.function.StreamBridge
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.EnableScheduling
import ru.itmo.clothesadvisor.configserver.adapter.filesystem.NativeConfigRefresh

@Configuration(proxyBeanMethods = false)
@Profile("native")
@ConditionalOnProperty(name = ["spring.cloud.bus.enabled"], havingValue = "true")
@EnableScheduling
internal class NativeConfigRefreshConfiguration {
    @Bean
    fun nativeConfigRefresh(
        @Value("\${app.config-repository:../config-repository}") repository: Path,
        matcher: ServiceMatcher,
        destinations: Destination.Factory,
        bridge: StreamBridge,
    ) = NativeConfigRefresh(repository) { service ->
        val event = RefreshRemoteApplicationEvent(this, matcher.busId, destinations.getDestination(service))
        check(bridge.send(BusConstants.OUTPUT, event))
    }
}
