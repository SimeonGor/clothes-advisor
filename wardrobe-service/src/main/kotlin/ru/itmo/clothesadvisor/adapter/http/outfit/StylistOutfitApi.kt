package ru.itmo.clothesadvisor.adapter.http.outfit

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.headers.Header
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Positive
import java.net.URI
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import reactor.core.publisher.Mono
import ru.itmo.clothesadvisor.adapter.http.ApiErrorResponse
import ru.itmo.clothesadvisor.adapter.http.rating.CreateRatingRequest
import ru.itmo.clothesadvisor.adapter.http.rating.RatingHistoryResponse
import ru.itmo.clothesadvisor.adapter.http.rating.RatingResponse
import ru.itmo.clothesadvisor.adapter.http.rating.UpdateRatingRequest
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser

@Tag(
    name = "Образы и оценки стилиста",
    description =
        "Действующий пользователь; доступ стилиста проверяется бизнес-правилами, отсутствие доступа скрывается как 404.",
)
@RequestMapping("/api/stylist/clients/{ownerId}/outfits")
internal interface StylistOutfitApi {
    @PostMapping
    @Operation(
        summary = "Создать образ клиента",
        description = "1..50 различных положительных itemIds клиента. Ответ плоский, с myRating.",
    )
    @ApiResponses(
        ApiResponse(
            responseCode = "201",
            description = "Создано",
            headers =
                [
                    Header(
                        name = "Location",
                        description = "URI созданного ресурса",
                        schema = Schema(type = "string", format = "uri"),
                    ),
                ],
            useReturnTypeSchema = true,
        ),
        ApiResponse(
            responseCode = "400",
            description =
                "Некорректные данные, параметры или доменные ограничения. Ошибки JSON/DTO: ApiErrorResponse; доменные ошибки: пустое тело.",
            content =
                [
                    Content(
                        mediaType = "application/json",
                        schema = Schema(implementation = ApiErrorResponse::class),
                    ),
                ],
        ),
        ApiResponse(
            responseCode = "404",
            description =
                "Ресурс отсутствует, не принадлежит владельцу или доступ не предоставлен; пустое тело",
            content = [Content()],
        ),
        ApiResponse(
            responseCode = "409",
            description = "Конфликт данных: пустое тело. Конфликт Idempotency-Key: ApiErrorResponse с idempotency_key_reused, idempotency_in_progress или idempotency_failed.",
            content = [Content(mediaType = "application/json", schema = Schema(implementation = ApiErrorResponse::class))],
        ),
    )
    fun create(
        @Parameter(hidden = true) user: CurrentUser,
        @PathVariable ownerId: Long,
        @Valid @RequestBody request: CreateOutfitRequest,
        @Parameter(description = "Ключ повтора: 1..255 печатных ASCII-символов. Другие данные, незавершённый или неуспешный запрос: 409; успех повторяется без выполнения.")
        @RequestHeader("Idempotency-Key", required = false) key: String?,
    ): Mono<ResponseEntity<StylistOutfitResponse>>

    @GetMapping
    @Operation(
        summary = "Список образов клиента",
        description = "По ID по убыванию, с собственной оценкой myRating.",
    )
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "Успешно",
            headers =
                [
                    Header(
                        name = "X-Total-Count",
                        description = "Общее число записей",
                        schema = Schema(type = "integer", format = "int64"),
                    ),
                ],
            useReturnTypeSchema = true,
        ),
        ApiResponse(
            responseCode = "400",
            description = "Некорректные параметры запроса",
            content = [Content()],
        ),
        ApiResponse(
            responseCode = "404",
            description =
                "Ресурс отсутствует, не принадлежит владельцу или доступ не предоставлен; пустое тело",
            content = [Content()],
        ),
    )
    fun list(
        @Parameter(hidden = true) user: CurrentUser,
        @PathVariable ownerId: Long,
        @RequestParam(defaultValue = "0") @Min(0) page: Int,
        @RequestParam(defaultValue = "50") @Min(1) @Max(50) size: Int,
    ): Mono<ResponseEntity<List<StylistOutfitResponse>>>

    @GetMapping("/{id}")
    @Operation(
        summary = "Карточка образа клиента",
        description = "Плоский ответ с nullable myRating.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Успешно", useReturnTypeSchema = true),
        ApiResponse(
            responseCode = "404",
            description =
                "Ресурс отсутствует, не принадлежит владельцу или доступ не предоставлен; пустое тело",
            content = [Content()],
        ),
    )
    fun get(
        @Parameter(hidden = true) user: CurrentUser,
        @PathVariable ownerId: Long,
        @PathVariable id: Long,
    ): Mono<StylistOutfitResponse>

    @PostMapping("/{id}/rating")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
        summary = "Оценить чужой образ",
        description = "Собственный образ оценивать нельзя. Повторная активная оценка — 409.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Создано", useReturnTypeSchema = true),
        ApiResponse(
            responseCode = "400",
            description =
                "Некорректные данные, параметры или доменные ограничения. Ошибки JSON/DTO: ApiErrorResponse; доменные ошибки: пустое тело.",
            content =
                [
                    Content(
                        mediaType = "application/json",
                        schema = Schema(implementation = ApiErrorResponse::class),
                    ),
                ],
        ),
        ApiResponse(
            responseCode = "404",
            description =
                "Ресурс отсутствует, не принадлежит владельцу или доступ не предоставлен; пустое тело",
            content = [Content()],
        ),
        ApiResponse(
            responseCode = "409",
            description =
                "У стилиста уже есть активная оценка этого образа или данные конфликтуют; пустое тело",
            content = [Content()],
        ),
    )
    fun createRating(
        @Parameter(hidden = true) user: CurrentUser,
        @PathVariable ownerId: Long,
        @PathVariable id: Long,
        @Valid @RequestBody request: CreateRatingRequest,
    ): Mono<RatingResponse>

    @PutMapping("/{id}/rating")
    @Operation(
        summary = "Изменить свою оценку",
        description = "Требуется актуальная положительная version; старое состояние архивируется.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Успешно", useReturnTypeSchema = true),
        ApiResponse(
            responseCode = "400",
            description =
                "Некорректные данные, параметры или доменные ограничения. Ошибки JSON/DTO: ApiErrorResponse; доменные ошибки: пустое тело.",
            content =
                [
                    Content(
                        mediaType = "application/json",
                        schema = Schema(implementation = ApiErrorResponse::class),
                    ),
                ],
        ),
        ApiResponse(
            responseCode = "404",
            description =
                "Ресурс отсутствует, не принадлежит владельцу или доступ не предоставлен; пустое тело",
            content = [Content()],
        ),
        ApiResponse(
            responseCode = "409",
            description = "Версия оценки устарела или данные конфликтуют; пустое тело",
            content = [Content()],
        ),
    )
    fun updateRating(
        @Parameter(hidden = true) user: CurrentUser,
        @PathVariable ownerId: Long,
        @PathVariable id: Long,
        @Valid @RequestBody request: UpdateRatingRequest,
    ): Mono<RatingResponse>

    @DeleteMapping("/{id}/rating")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
        summary = "Отозвать свою оценку",
        description = "Требуется актуальная положительная version; отсутствие оценки — 404.",
    )
    @ApiResponses(
        ApiResponse(
            responseCode = "204",
            description = "Выполнено; пустое тело",
            content = [Content()],
        ),
        ApiResponse(
            responseCode = "400",
            description = "Некорректные параметры запроса",
            content = [Content()],
        ),
        ApiResponse(
            responseCode = "404",
            description =
                "Ресурс отсутствует, не принадлежит владельцу или доступ не предоставлен; пустое тело",
            content = [Content()],
        ),
        ApiResponse(
            responseCode = "409",
            description = "Конфликт версии, состояния или ограничений данных; пустое тело",
            content = [Content()],
        ),
    )
    fun withdrawRating(
        @Parameter(hidden = true) user: CurrentUser,
        @PathVariable ownerId: Long,
        @PathVariable id: Long,
        @RequestParam @Positive version: Long,
    ): Mono<Void>

    @GetMapping("/{id}/ratings/history")
    @Operation(
        summary = "История оценок клиента",
        description = "Текущие и архивные оценки доступного образа.",
    )
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "Успешно",
            headers =
                [
                    Header(
                        name = "X-Total-Count",
                        description = "Общее число записей",
                        schema = Schema(type = "integer", format = "int64"),
                    ),
                ],
            useReturnTypeSchema = true,
        ),
        ApiResponse(
            responseCode = "400",
            description = "Некорректные параметры запроса",
            content = [Content()],
        ),
        ApiResponse(
            responseCode = "404",
            description =
                "Ресурс отсутствует, не принадлежит владельцу или доступ не предоставлен; пустое тело",
            content = [Content()],
        ),
    )
    fun history(
        @Parameter(hidden = true) user: CurrentUser,
        @PathVariable ownerId: Long,
        @PathVariable id: Long,
        @RequestParam(defaultValue = "0") @Min(0) page: Int,
        @RequestParam(defaultValue = "50") @Min(1) @Max(50) size: Int,
    ): Mono<ResponseEntity<List<RatingHistoryResponse>>>
}
