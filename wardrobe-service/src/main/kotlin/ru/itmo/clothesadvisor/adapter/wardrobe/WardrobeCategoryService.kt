package ru.itmo.clothesadvisor.adapter.wardrobe

import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeCategory
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeCategoryRepository

@Service
@Transactional(readOnly = true)
internal class WardrobeCategoryService(
    private val wardrobeCategories: WardrobeCategoryRepository,
) {
    fun list(pageable: Pageable): List<WardrobeCategory> =
        wardrobeCategories.findAllByOrderByIdAsc(pageable)

    fun getById(id: Long): WardrobeCategory =
        wardrobeCategories.findById(id) ?: throw UnknownWardrobeCategoryException()
}

internal class UnknownWardrobeCategoryException : RuntimeException()
