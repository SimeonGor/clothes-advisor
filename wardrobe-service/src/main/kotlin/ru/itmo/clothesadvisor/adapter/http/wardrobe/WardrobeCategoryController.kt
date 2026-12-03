package ru.itmo.clothesadvisor.adapter.http.wardrobe

import org.springframework.web.bind.annotation.RestController
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.adapter.http.toPageRequest

@RestController
internal class WardrobeCategoryController(
    private val wardrobeCategories: ReactiveWardrobeCategoryService,
) : WardrobeCategoryApi {
    override fun list(
        page: Int,
        size: Int,
    ): Mono<List<WardrobeCategoryResponse>> =
        wardrobeCategories.list(toPageRequest(page, size)).map { categories ->
            categories.map {
                WardrobeCategoryResponse(requireNotNull(it.id), it.code, it.name)
            }
        }
}
