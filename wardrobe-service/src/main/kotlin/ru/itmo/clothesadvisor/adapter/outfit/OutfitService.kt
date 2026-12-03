package ru.itmo.clothesadvisor.adapter.outfit

import jakarta.validation.ConstraintViolationException
import jakarta.validation.Validator
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.adapter.account.BlockingAccountClient
import ru.itmo.clothesadvisor.adapter.http.outfit.CreateOutfitRequest
import ru.itmo.clothesadvisor.adapter.http.outfit.OutfitResponse
import ru.itmo.clothesadvisor.adapter.http.outfit.OutfitWeatherDto
import ru.itmo.clothesadvisor.adapter.http.outfit.StylistOutfitResponse
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.adapter.persistence.outfit.Outfit
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitItem
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitItemId
import ru.itmo.clothesadvisor.domain.outfit.OutfitSource
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitWeather
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitItemRepository
import ru.itmo.clothesadvisor.adapter.persistence.messaging.WardrobeEventOutbox
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitRepository
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitWeatherRepository
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemRepository
import ru.itmo.clothesadvisor.adapter.persistence.weather.PrecipitationTypeRepository
import ru.itmo.clothesadvisor.adapter.rating.OutfitRatingService
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.CREATE_OUTFIT
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyService
import tools.jackson.core.type.TypeReference
import ru.itmo.clothesadvisor.application.outfit.*
import ru.itmo.clothesadvisor.application.port.outfit.*

internal class InvalidOutfitRequestException : RuntimeException()

@Service
internal class OutfitService(
    private val outfits: OutfitRepository,
    private val composition: OutfitItemRepository,
    private val weather: OutfitWeatherRepository,
    private val wardrobe: WardrobeItemRepository,
    private val precipitation: PrecipitationTypeRepository,
    private val accounts: BlockingAccountClient,
    private val ratings: OutfitRatingService,
    private val validator: Validator,
    private val idempotency: IdempotencyService,
    private val outbox: WardrobeEventOutbox,
    transactionManager: PlatformTransactionManager,
) {
    private val writeTransaction = TransactionTemplate(transactionManager)
    private val readTransaction =
        TransactionTemplate(transactionManager).apply {
            isReadOnly = true
            isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
        }
    private val useCase = Outfits(object : OutfitsStore {
        override fun sourceExists(ownerId: Long, sourceId: Long) = outfits.findLockedByIdAndOwnerId(sourceId, ownerId) != null
        override fun precipitationExists(id: Long) = precipitation.existsById(id)
        override fun ownedItemsCount(ownerId: Long, ids: List<Long>) = wardrobe.countByOwnerIdAndIdIn(ownerId, ids)
        override fun create(ownerId: Long, authorId: Long, source: String, draft: OutfitDraft) =
            outfits.create(ownerId, authorId, OutfitSource.valueOf(source), draft.name, draft.occasion, draft.preferredStyle, draft.explanation).record()
        override fun saveWeather(id: Long, value: Weather) { weather.insert(OutfitWeather(id, value.temperatureC, value.precipitationTypeId, value.windSpeedMps)) }
        override fun saveItems(id: Long, ids: List<Long>) { composition.insertAll(ids.mapIndexed { position, itemId -> OutfitItem(OutfitItemId(id, itemId), position) }) }
        override fun lock(ownerId: Long, id: Long) = outfits.findLockedByIdAndOwnerId(id, ownerId)?.record()
        override fun archiveRatings(id: Long) = ratings.archiveForDeletion(id)
        override fun delete(outfit: OutfitRecord) { outfits.delete(Outfit(outfit.ownerId, outfit.authorId,
            OutfitSource.valueOf(outfit.source), outfit.name, outfit.createdAt, outfit.occasion,
            outfit.preferredStyle, outfit.explanation).also { it.id = outfit.id }) }
        override fun publishCreated(id: Long, ownerId: Long) = outbox.outfit("StylistOutfitCreated", id, ownerId)
    })

    fun create(ownerId: Long, request: CreateOutfitRequest, key: String? = null): OutfitResponse =
        idempotency.execute(
            ownerId, CREATE_OUTFIT, key, listOf(ownerId, request),
            object : TypeReference<OutfitResponse>() {},
        ) { completion ->
            completion.commit {
                writeTransaction.execute { create(ownerId, ownerId, OutfitSource.USER, request) }
            }
        }

    fun createAi(
        ownerId: Long,
        request: CreateOutfitRequest,
        occasion: String? = null,
        preferredStyle: String? = null,
        explanation: String? = null,
        sourceOutfitId: Long? = null,
    ): OutfitResponse =
        writeTransaction.execute {
            useCase.requireSource(ownerId, sourceOutfitId)
            create(ownerId, ownerId, OutfitSource.AI, request, occasion, preferredStyle, explanation)
        }

    fun createForClient(
        stylistId: Long,
        ownerId: Long,
        request: CreateOutfitRequest,
        key: String? = null,
    ): StylistOutfitResponse {
        accounts.requireStylistAccess(stylistId, ownerId)
        val created = idempotency.execute(
            stylistId, CREATE_OUTFIT, key, listOf(ownerId, request),
            object : TypeReference<OutfitResponse>() {},
        ) { completion ->
            completion.commit {
                writeTransaction.execute {
                    create(ownerId, stylistId, OutfitSource.STYLIST, request, publishCreated = true)
                }
            }
        }
        return StylistOutfitResponse(created, null)
    }

    @Transactional(propagation = Propagation.MANDATORY)
    fun createForStylistRequest(
        stylistId: Long,
        ownerId: Long,
        request: CreateOutfitRequest,
        explanation: String,
    ): OutfitResponse = create(ownerId, stylistId, OutfitSource.STYLIST, request, explanation = explanation)

    fun list(ownerId: Long, pageable: Pageable): Page<OutfitResponse> = readTransaction.execute {
        val page = outfits.findAllByOwnerIdOrderByIdDesc(ownerId, pageable)
        PageImpl(toResponses(page.content), page.pageable, page.totalElements)
    }

    fun listForClient(
        stylistId: Long,
        ownerId: Long,
        pageable: Pageable,
    ): Page<StylistOutfitResponse> {
        accounts.requireStylistAccess(stylistId, ownerId)
        return readTransaction.execute {
            val page = list(ownerId, pageable)
            val ownRatings = ratings.ownRatings(stylistId, page.content.map { it.id })
            page.map { StylistOutfitResponse(it, ownRatings[it.id]) }
        }
    }

    fun get(ownerId: Long, id: Long): OutfitResponse =
        readTransaction.execute { toResponses(listOf(findOwnedOutfit(ownerId, id))).single() }

    fun getForClient(stylistId: Long, ownerId: Long, id: Long): StylistOutfitResponse {
        accounts.requireStylistAccess(stylistId, ownerId)
        return readTransaction.execute {
            StylistOutfitResponse(
                get(ownerId, id),
                ratings.ownRatings(stylistId, listOf(id))[id],
            )
        }
    }

    fun delete(ownerId: Long, id: Long) {
        writeTransaction.executeWithoutResult {
            useCase.delete(ownerId, id)
        }
    }

    private fun create(
        ownerId: Long,
        authorId: Long,
        source: OutfitSource,
        request: CreateOutfitRequest,
        occasion: String? = null,
        preferredStyle: String? = null,
        explanation: String? = null,
        publishCreated: Boolean = false,
    ): OutfitResponse {
        val violations = validator.validate(request)
        if (violations.isNotEmpty()) {
            throw ConstraintViolationException(violations)
        }
        val created = try {
            useCase.create(ownerId, authorId, source.name, OutfitDraft(request.name, request.itemIds,
                Weather(request.weather.temperatureC, request.weather.precipitationTypeId, request.weather.windSpeedMps),
                occasion, preferredStyle, explanation), publishCreated)
        } catch (_: InvalidOutfit) { throw InvalidOutfitRequestException() }
        val outfit = created.outfit
        return OutfitResponse(outfit.id, outfit.ownerId, outfit.authorId, OutfitSource.valueOf(outfit.source), outfit.name,
            created.itemIds, request.weather, outfit.createdAt, occasion = outfit.occasion,
            preferredStyle = outfit.preferredStyle, explanation = outfit.explanation)
    }

    private fun Outfit.record() = OutfitRecord(requireNotNull(id), ownerId, authorId, source.name, name, createdAt, occasion, preferredStyle, explanation)

    private fun findOwnedOutfit(ownerId: Long, id: Long): Outfit =
        outfits.findByIdAndOwnerId(id, ownerId) ?: throw EntityNotFoundException()

    private fun toResponses(outfitRows: List<Outfit>): List<OutfitResponse> {
        if (outfitRows.isEmpty()) {
            return emptyList()
        }

        val ids = outfitRows.map { requireNotNull(it.id) }
        val itemsByOutfit =
            composition.findAllByIdOutfitIdInOrderByPositionAsc(ids).groupBy { it.id.outfitId }
        val weatherByOutfit = weather.findAllByIdIn(ids).associateBy { it.id }
        val counts = ratings.counts(ids)

        return outfitRows.map {
            val id = requireNotNull(it.id)
            val weather = weatherByOutfit.getValue(id)

            OutfitResponse(
                id,
                it.ownerId,
                it.authorId,
                it.source,
                it.name,
                itemsByOutfit.getValue(id).map { item -> item.id.wardrobeItemId },
                OutfitWeatherDto(
                    weather.temperatureC,
                    weather.precipitationTypeId,
                    weather.windSpeedMps,
                ),
                it.createdAt,
                counts[id]?.likes ?: 0,
                counts[id]?.dislikes ?: 0,
                it.occasion,
                it.preferredStyle,
                it.explanation,
            )
        }
    }
}
