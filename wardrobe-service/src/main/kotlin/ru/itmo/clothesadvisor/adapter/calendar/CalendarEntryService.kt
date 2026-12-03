package ru.itmo.clothesadvisor.adapter.calendar

import jakarta.validation.ConstraintViolationException
import jakarta.validation.Validator
import java.time.LocalDate
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.adapter.http.calendar.CalendarEntryResponse
import ru.itmo.clothesadvisor.adapter.http.calendar.CreateCalendarEntryRequest
import ru.itmo.clothesadvisor.adapter.http.calendar.DeleteCalendarEntryRequest
import ru.itmo.clothesadvisor.adapter.http.calendar.UpdateCalendarEntryRequest
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser
import ru.itmo.clothesadvisor.adapter.persistence.calendar.CalendarEntry
import ru.itmo.clothesadvisor.domain.idempotency.IdempotencyOperation.CREATE_CALENDAR_ENTRY
import ru.itmo.clothesadvisor.adapter.persistence.calendar.CalendarEntryRepository
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitRepository
import ru.itmo.clothesadvisor.adapter.idempotency.IdempotencyService
import tools.jackson.core.type.TypeReference
import ru.itmo.clothesadvisor.application.calendar.*
import ru.itmo.clothesadvisor.application.port.calendar.*
import ru.itmo.clothesadvisor.adapter.wardrobe.versioned

internal typealias InvalidCalendarRangeException = InvalidCalendarRange

@Service
internal class CalendarEntryService(
    private val entries: CalendarEntryRepository,
    private val outfits: OutfitRepository,
    private val validator: Validator,
    private val idempotency: IdempotencyService,
    transactionManager: PlatformTransactionManager,
) {
    private val writeTransaction = TransactionTemplate(transactionManager)
    private val readTransaction = TransactionTemplate(transactionManager).apply {
        isReadOnly = true
        isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
    }
    private val useCase = CalendarEntries(object : CalendarStore {
        override fun outfitExists(ownerId: Long, id: Long) = outfits.findByIdAndOwnerId(id, ownerId) != null
        override fun create(ownerId: Long, details: CalendarDetails) = entries.create(ownerId, details.date, details.outfitId, details.status).snapshot()
        override fun find(ownerId: Long, id: Long) = entries.findByIdAndOwnerId(id, ownerId)?.snapshot()
        override fun lock(ownerId: Long, id: Long) = entries.findLocked(id, ownerId)?.snapshot()
        override fun archive(ownerId: Long, id: Long, version: Long) = entries.archive(id, ownerId, version) == 1
        override fun update(ownerId: Long, id: Long, version: Long, details: CalendarDetails) =
            entries.update(id, ownerId, version, details.date, details.outfitId, details.status) == 1
        override fun delete(ownerId: Long, id: Long, version: Long) = entries.delete(id, ownerId, version) == 1
    })

    fun create(user: CurrentUser, request: CreateCalendarEntryRequest, key: String? = null): CalendarEntryResponse {
        requireUser(user)
        validate(request)
        return idempotency.execute(
            user.id, CREATE_CALENDAR_ENTRY, key, listOf(user.id, request),
            object : TypeReference<CalendarEntryResponse>() {},
        ) { completion ->
            completion.commit {
                writeTransaction.execute {
                    response(useCase.create(user.id, CalendarDetails(request.date, request.outfitId, request.status)))
                }
            }
        }
    }

    fun get(user: CurrentUser, id: Long): CalendarEntryResponse {
        requireUser(user)
        return response(useCase.get(user.id, id))
    }

    fun list(user: CurrentUser, from: LocalDate, to: LocalDate, pageable: Pageable): Page<CalendarEntryResponse> {
        requireUser(user)
        useCase.requireRange(from, to)
        return readTransaction.execute {
            PageImpl(
                entries.findPage(user.id, from, to, pageable.pageSize, pageable.offset).map(::response),
                pageable, entries.countOwned(user.id, from, to),
            )
        }
    }

    fun update(user: CurrentUser, id: Long, request: UpdateCalendarEntryRequest): CalendarEntryResponse {
        requireUser(user)
        validate(request)
        return writeTransaction.execute {
            versioned { response(useCase.update(user.id, id, request.version,
                CalendarDetails(request.date, request.outfitId, request.status))) }
        }
    }

    fun delete(user: CurrentUser, id: Long, version: Long) {
        requireUser(user)
        validate(DeleteCalendarEntryRequest(version))
        writeTransaction.executeWithoutResult {
            versioned { useCase.delete(user.id, id, version) }
        }
    }

    private fun requireUser(user: CurrentUser) {
        ru.itmo.clothesadvisor.application.access.UserAccess.requireRole(user.role.name, "USER", "USER role required")
    }

    private fun validate(request: Any) {
        val violations = validator.validate(request)
        if (violations.isNotEmpty()) throw ConstraintViolationException(violations)
    }

    private fun CalendarEntry.snapshot() = CalendarSnapshot(id, ownerId, CalendarDetails(calendarDate, outfitId, status),
        version, createdAt, modifiedAt)

    private fun response(row: CalendarSnapshot) = CalendarEntryResponse(row.id, row.ownerId, row.details.date,
        row.details.outfitId, row.details.status, row.version, row.createdAt, row.modifiedAt)

    private fun response(row: CalendarEntry) = CalendarEntryResponse(
        row.id, row.ownerId, row.calendarDate, row.outfitId, row.status, row.version, row.createdAt, row.modifiedAt,
    )
}
