package ru.itmo.clothesadvisor.adapter.stylistrequest

import jakarta.validation.ConstraintViolationException
import jakarta.validation.Validator
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.adapter.account.BlockingAccountClient
import ru.itmo.clothesadvisor.adapter.http.outfit.CreateOutfitRequest
import ru.itmo.clothesadvisor.adapter.http.outfit.OutfitWeatherDto
import ru.itmo.clothesadvisor.adapter.http.stylistrequest.AnswerStylistRequest
import ru.itmo.clothesadvisor.adapter.http.stylistrequest.CancelStylistRequest
import ru.itmo.clothesadvisor.adapter.http.stylistrequest.CreateStylistRequest
import ru.itmo.clothesadvisor.adapter.http.stylistrequest.StylistRequestResponse
import ru.itmo.clothesadvisor.adapter.http.stylistrequest.StylistRequestAnswerResponse
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.CREATE_STYLIST_REQUEST
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.ANSWER_STYLIST_REQUEST
import ru.itmo.clothesadvisor.adapter.persistence.stylistrequest.StylistRequest
import ru.itmo.clothesadvisor.domain.stylistrequest.StylistRequestStatus
import ru.itmo.clothesadvisor.domain.stylistrequest.StylistRequestWeather
import ru.itmo.clothesadvisor.adapter.account.UserRole
import ru.itmo.clothesadvisor.adapter.persistence.stylistrequest.StylistRequestRepository
import ru.itmo.clothesadvisor.adapter.persistence.messaging.WardrobeEventOutbox
import ru.itmo.clothesadvisor.adapter.persistence.stylistrequest.StylistRequestAnswerRepository
import ru.itmo.clothesadvisor.adapter.persistence.weather.PrecipitationTypeRepository
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyService
import ru.itmo.clothesadvisor.adapter.outfit.OutfitService
import tools.jackson.core.type.TypeReference
import ru.itmo.clothesadvisor.application.port.stylistrequest.*
import ru.itmo.clothesadvisor.application.stylistrequest.*
import ru.itmo.clothesadvisor.adapter.wardrobe.versioned

internal class UnknownRequestPrecipitationException : RuntimeException()

@Service
internal class StylistRequestService(
    private val requests: StylistRequestRepository,
    private val answers: StylistRequestAnswerRepository,
    private val outfits: OutfitService,
    private val precipitation: PrecipitationTypeRepository,
    private val accounts: BlockingAccountClient,
    private val validator: Validator,
    private val idempotency: IdempotencyService,
    private val outbox: WardrobeEventOutbox,
    transactionManager: PlatformTransactionManager,
) {
    private val writeTransaction = TransactionTemplate(transactionManager)
    private val readTransaction = TransactionTemplate(transactionManager).apply {
        isReadOnly = true
        isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
    }
    private val useCase = StylistRequests(object : StylistRequestsStore {
        override fun precipitationExists(id: Long) = precipitation.existsById(id)
        override fun create(ownerId: Long, stylistId: Long, wishes: String) = requests.create(ownerId, stylistId, wishes)
        override fun saveWeather(id: Long, weather: StylistRequestWeather) { requests.insertWeather(id, weather) }
        override fun find(id: Long, ownerId: Long, stylistId: Long?) = requests.findOwned(id, ownerId, stylistId)?.snapshot()
        override fun lock(id: Long, ownerId: Long) = requests.findLocked(id, ownerId)?.snapshot()
        override fun archive(id: Long, ownerId: Long, version: Long) = requests.archive(id, ownerId, version) == 1
        override fun cancel(id: Long, ownerId: Long, version: Long) = requests.cancel(id, ownerId, version) == 1
        override fun createOutfit(stylistId: Long, ownerId: Long, name: String, items: List<Long?>,
                                  weather: StylistRequestWeather, explanation: String) =
            outfits.createForStylistRequest(stylistId, ownerId, CreateOutfitRequest(name, items,
                OutfitWeatherDto(weather.temperatureC, weather.precipitationTypeId, weather.windSpeedMps)), explanation).id
        override fun saveAnswer(id: Long, outfitId: Long) { answers.insert(id, outfitId) }
        override fun answer(id: Long, ownerId: Long, stylistId: Long, version: Long) = requests.answer(id, ownerId, stylistId, version) == 1
        override fun publish(type: String, id: Long, ownerId: Long, stylistId: Long) = outbox.stylistRequest(type, id, ownerId, stylistId)
    })

    fun create(user: CurrentUser, request: CreateStylistRequest, key: String? = null): StylistRequestResponse {
        requireRole(user, UserRole.USER)
        validate(request)
        accounts.requireStylistAccess(request.stylistId, user.id)
        return idempotency.execute(
            user.id, CREATE_STYLIST_REQUEST, key, listOf(user.id, request),
            object : TypeReference<StylistRequestResponse>() {},
        ) { completion ->
            completion.commit {
                writeTransaction.execute {
                    try {
                        response(useCase.create(user.id, request.stylistId, request.wishes, StylistRequestWeather(
                            request.weather.temperatureC, request.weather.precipitationTypeId, request.weather.windSpeedMps)).row())
                    } catch (_: UnknownPrecipitation) { throw UnknownRequestPrecipitationException() }
                }
            }
        }
    }

    fun get(user: CurrentUser, id: Long): StylistRequestResponse {
        requireRole(user, UserRole.USER)
        return readTransaction.execute { response(find(id, user.id)) }
    }

    fun list(user: CurrentUser, pageable: Pageable): Page<StylistRequestResponse> {
        requireRole(user, UserRole.USER)
        return listOwned(user.id, null, pageable)
    }

    fun getForClient(user: CurrentUser, ownerId: Long, id: Long): StylistRequestResponse {
        requireRole(user, UserRole.STYLIST)
        accounts.requireStylistAccess(user.id, ownerId)
        return readTransaction.execute { response(find(id, ownerId, user.id)) }
    }

    fun listForClient(user: CurrentUser, ownerId: Long, pageable: Pageable): Page<StylistRequestResponse> {
        requireRole(user, UserRole.STYLIST)
        accounts.requireStylistAccess(user.id, ownerId)
        return listOwned(ownerId, user.id, pageable)
    }

    fun cancel(user: CurrentUser, id: Long, request: CancelStylistRequest): StylistRequestResponse {
        requireRole(user, UserRole.USER)
        validate(request)
        return writeTransaction.execute {
            versioned { response(useCase.cancel(user.id, id, request.version).row()) }
        }
    }

    fun answer(
        user: CurrentUser,
        ownerId: Long,
        id: Long,
        request: AnswerStylistRequest,
        key: String? = null,
    ): StylistRequestResponse {
        requireRole(user, UserRole.STYLIST)
        validate(request)
        accounts.requireStylistAccess(user.id, ownerId)
        return idempotency.execute(
            user.id, ANSWER_STYLIST_REQUEST, key, listOf(ownerId, id, request),
            object : TypeReference<StylistRequestResponse>() {},
        ) { completion ->
            completion.commit {
                writeTransaction.execute {
                    versioned { response(useCase.answer(user.id, ownerId, id, request.version, request.name,
                        request.itemIds, request.explanation).row()) }
                }
            }
        }
    }

    private fun listOwned(ownerId: Long, stylistId: Long?, pageable: Pageable): Page<StylistRequestResponse> =
        readTransaction.execute {
            PageImpl(
                responses(requests.findPage(ownerId, stylistId, pageable.pageSize, pageable.offset)),
                pageable, requests.countOwned(ownerId, stylistId),
            )
        }

    private fun find(id: Long, ownerId: Long, stylistId: Long? = null) =
        requests.findOwned(id, ownerId, stylistId) ?: throw EntityNotFoundException()

    private fun requireRole(user: CurrentUser, role: UserRole) {
        ru.itmo.clothesadvisor.application.access.UserAccess.requireRole(user.role.name, role.name, "$role role required")
    }

    private fun validate(request: Any) {
        val violations = validator.validate(request)
        if (violations.isNotEmpty()) throw ConstraintViolationException(violations)
    }

    private fun StylistRequest.snapshot() = RequestSnapshot(id, ownerId, stylistId, wishes, status, version, createdAt, modifiedAt, weather)
    private fun RequestSnapshot.row() = StylistRequest(id, ownerId, stylistId, wishes, status, version, createdAt, modifiedAt, weather)

    private fun weather(row: StylistRequest) =
        OutfitWeatherDto(row.weather.temperatureC, row.weather.precipitationTypeId, row.weather.windSpeedMps)

    private fun response(row: StylistRequest) = responses(listOf(row)).single()

    private fun responses(rows: List<StylistRequest>): List<StylistRequestResponse> {
        val answeredIds = rows.filter { it.status == StylistRequestStatus.ANSWERED }.map { it.id }
        val byRequest = if (answeredIds.isEmpty()) emptyMap()
            else answers.findAllByRequestIdIn(answeredIds).associateBy { it.requestId }
        return rows.map { row ->
            StylistRequestResponse(
                row.id, row.ownerId, row.stylistId, row.wishes, weather(row),
                row.status, row.version, row.createdAt, row.modifiedAt,
                byRequest[row.id]?.let { StylistRequestAnswerResponse(it.outfitId, it.explanation, it.createdAt) },
            )
        }
    }
}
