package ru.itmo.clothesadvisor.accountservice.adapter.http.user

import org.springframework.web.bind.annotation.RestController
import ru.itmo.clothesadvisor.accountservice.adapter.http.pageRequest

@RestController
internal class StylistDirectoryController(private val stylists: StylistDirectoryService) : StylistDirectoryApi {
    override fun list(
        page: Int,
        size: Int,
    ) = stylists.list(pageRequest(page, size))
}
