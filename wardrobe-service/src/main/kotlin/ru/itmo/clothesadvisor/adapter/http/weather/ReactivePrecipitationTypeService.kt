package ru.itmo.clothesadvisor.adapter.http.weather

import ru.itmo.clothesadvisor.adapter.weather.PrecipitationTypeService

import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.adapter.persistence.weather.PrecipitationType
import ru.itmo.clothesadvisor.adapter.http.blockingCall

@Service
internal class ReactivePrecipitationTypeService(private val precipitation: PrecipitationTypeService) {
    fun list(pageable: Pageable): Mono<List<PrecipitationType>> =
        blockingCall { precipitation.list(pageable) }
}
