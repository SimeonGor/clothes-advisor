package ru.itmo.clothesadvisor.adapter.http.ai

import java.net.URI
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser

@RestController
internal class AiOutfitController(private val outfits: ReactiveAiOutfitService) : AiOutfitApi {
    override fun replace(
        user: CurrentUser,
        id: Long,
        request: CreateAiOutfitReplacementRequest,
        key: String?,
    ) = outfits.replace(user.id, id, request, key).map {
        ResponseEntity.created(URI("/api/outfits/${it.id}")).body(it)
    }

    override fun create(
        user: CurrentUser,
        request: CreateAiOutfitRequest,
        key: String?,
    ) =
        outfits.create(user.id, request, key).map {
            ResponseEntity.created(URI("/api/outfits/${it.id}")).body(it)
        }
}
