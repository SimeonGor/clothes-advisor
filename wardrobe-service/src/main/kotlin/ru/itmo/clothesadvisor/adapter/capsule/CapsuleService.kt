package ru.itmo.clothesadvisor.adapter.capsule

import jakarta.validation.ConstraintViolationException
import jakarta.validation.Validator
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.adapter.http.capsule.CapsuleResponse
import ru.itmo.clothesadvisor.adapter.http.capsule.CreateCapsuleRequest
import ru.itmo.clothesadvisor.adapter.http.ai.CreateAiCapsuleRequest
import ru.itmo.clothesadvisor.adapter.http.outfit.OutfitWeatherDto
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.adapter.persistence.capsule.Capsule
import ru.itmo.clothesadvisor.adapter.persistence.capsule.CapsuleItem
import ru.itmo.clothesadvisor.adapter.persistence.capsule.CapsuleItemId
import ru.itmo.clothesadvisor.adapter.persistence.capsule.CapsuleWeather
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.CREATE_CAPSULE
import ru.itmo.clothesadvisor.adapter.persistence.capsule.CapsuleItemRepository
import ru.itmo.clothesadvisor.adapter.persistence.capsule.CapsuleRepository
import ru.itmo.clothesadvisor.adapter.persistence.capsule.CapsuleWeatherRepository
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemRepository
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyService
import tools.jackson.core.type.TypeReference
import ru.itmo.clothesadvisor.application.capsule.*
import ru.itmo.clothesadvisor.application.port.capsule.*
import ru.itmo.clothesadvisor.application.outfit.Weather
import ru.itmo.clothesadvisor.domain.capsule.CapsuleSource

internal class InvalidCapsuleRequestException : RuntimeException()

@Service
internal class CapsuleService(
    private val capsules: CapsuleRepository,
    private val composition: CapsuleItemRepository,
    private val weather: CapsuleWeatherRepository,
    private val wardrobe: WardrobeItemRepository,
    private val validator: Validator,
    private val idempotency: IdempotencyService,
    transactionManager: PlatformTransactionManager,
) {
    private val writeTransaction = TransactionTemplate(transactionManager)
    private val readTransaction = TransactionTemplate(transactionManager).apply {
        isReadOnly = true
        isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
    }
    private val useCase = Capsules(object : CapsulesStore {
        override fun ownedItemsCount(ownerId: Long, ids: List<Long>) = wardrobe.countByOwnerIdAndIdIn(ownerId, ids)
        override fun create(ownerId: Long, name: String) = capsules.create(ownerId, name).record()
        override fun createAi(ownerId: Long, name: String, occasion: String?, preferredStyle: String?, explanation: String) =
            capsules.createAi(ownerId, name, occasion, preferredStyle, explanation).record()
        override fun saveItems(id: Long, ids: List<Long>) { composition.insertAll(ids.mapIndexed { position, itemId ->
            CapsuleItem(CapsuleItemId(id, itemId), position) }) }
        override fun saveWeather(id: Long, value: Weather) { weather.insert(CapsuleWeather(id, value.temperatureC, value.precipitationTypeId, value.windSpeedMps)) }
        override fun lock(ownerId: Long, id: Long) = capsules.findLockedByIdAndOwnerId(id, ownerId)?.record()
        override fun delete(capsule: CapsuleRecord) = capsules.delete(capsule.row())
    })

    fun create(user: CurrentUser, request: CreateCapsuleRequest, key: String? = null): CapsuleResponse {
        requireUser(user)
        val violations = validator.validate(request)
        if (violations.isNotEmpty()) throw ConstraintViolationException(violations)
        val ids = try { useCase.validateIds(request.itemIds) } catch (_: InvalidCapsule) { throw InvalidCapsuleRequestException() }
        return idempotency.execute(
            user.id, CREATE_CAPSULE, key, listOf(user.id, request),
            object : TypeReference<CapsuleResponse>() {},
        ) { completion ->
            completion.commit {
                writeTransaction.execute {
                    toResponse(useCase.create(user.id, request.name, ids).row(), ids)
                }
            }
        }
    }

    fun createAi(ownerId: Long, request: CreateAiCapsuleRequest, ids: List<Long>, explanation: String): CapsuleResponse =
        writeTransaction.execute {
            val capsule = useCase.createAi(ownerId, request.name, ids,
                Weather(request.weather.temperatureC, request.weather.precipitationTypeId, request.weather.windSpeedMps),
                request.occasion, request.preferredStyle, explanation)
            toResponse(capsule.row(), ids, request.weather)
        }

    fun list(user: CurrentUser, pageable: Pageable): Page<CapsuleResponse> {
        requireUser(user)
        return readTransaction.execute {
            val rows = capsules.findPage(user.id, pageable.pageSize, pageable.offset)
            PageImpl(toResponses(rows), pageable, capsules.countByOwnerId(user.id))
        }
    }

    fun get(user: CurrentUser, id: Long): CapsuleResponse {
        requireUser(user)
        return readTransaction.execute {
            val capsule = capsules.findByIdAndOwnerId(id, user.id) ?: throw EntityNotFoundException()
            toResponses(listOf(capsule)).single()
        }
    }

    fun delete(user: CurrentUser, id: Long) {
        requireUser(user)
        writeTransaction.executeWithoutResult {
            useCase.delete(user.id, id)
        }
    }

    private fun requireUser(user: CurrentUser) {
        ru.itmo.clothesadvisor.application.access.UserAccess.requireRole(user.role.name, "USER", "USER role required")
    }

    private fun toResponses(rows: List<Capsule>): List<CapsuleResponse> {
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map { it.id }
        val items = composition.findRows(ids).groupBy { it.id.capsuleId }
        val weatherByCapsule = weather.findAllByIdIn(ids).associateBy { it.id }
        return rows.map { capsule ->
            val weather = weatherByCapsule[capsule.id]?.let {
                OutfitWeatherDto(it.temperatureC, it.precipitationTypeId, it.windSpeedMps)
            }
            toResponse(capsule, items.getValue(capsule.id).map { it.id.wardrobeItemId }, weather)
        }
    }

    private fun Capsule.record() = CapsuleRecord(id, ownerId, name, createdAt, source.name, occasion, preferredStyle, explanation)
    private fun CapsuleRecord.row() = Capsule(id, ownerId, name, createdAt, CapsuleSource.valueOf(source), occasion, preferredStyle, explanation)

    private fun toResponse(capsule: Capsule, ids: List<Long>, weather: OutfitWeatherDto? = null) =
        CapsuleResponse(capsule.id, capsule.ownerId, capsule.name, ids, capsule.createdAt,
            capsule.source, weather, capsule.occasion, capsule.preferredStyle, capsule.explanation)
}
