package ru.itmo.clothesadvisor.adapter.http.wardrobe

import ru.itmo.clothesadvisor.adapter.wardrobe.WardrobeCategoryService

import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeCategory
import ru.itmo.clothesadvisor.adapter.http.blockingCall

@Service
internal class ReactiveWardrobeCategoryService(private val categories: WardrobeCategoryService) {
    fun list(pageable: Pageable): Mono<List<WardrobeCategory>> =
        blockingCall { categories.list(pageable) }
}
