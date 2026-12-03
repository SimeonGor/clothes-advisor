package ru.itmo.clothesadvisor.application.calendar

import ru.itmo.clothesadvisor.application.port.calendar.CalendarStore

import java.time.Instant
import java.time.LocalDate
import ru.itmo.clothesadvisor.application.wardrobe.VersionConflict
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.calendar.CalendarEntryStatus

internal data class CalendarDetails(val date: LocalDate, val outfitId: Long, val status: CalendarEntryStatus)
internal class InvalidCalendarRange : RuntimeException()
internal data class CalendarSnapshot(
    val id: Long, val ownerId: Long, val details: CalendarDetails, val version: Long,
    val createdAt: Instant, val modifiedAt: Instant,
)
internal class CalendarEntries(private val store: CalendarStore) {
    fun requireRange(from: LocalDate, to: LocalDate) {
        if (from > to) throw InvalidCalendarRange()
    }

    fun create(ownerId: Long, details: CalendarDetails): CalendarSnapshot {
        requireOutfit(ownerId, details.outfitId)
        return store.create(ownerId, details)
    }
    fun get(ownerId: Long, id: Long) = store.find(ownerId, id) ?: throw EntityNotFoundException()

    fun update(ownerId: Long, id: Long, version: Long, details: CalendarDetails): CalendarSnapshot {
        val previous = locked(ownerId, id, version)
        if (previous.details == details) return previous
        requireOutfit(ownerId, details.outfitId)
        if (!store.archive(ownerId, id, version)) throw conflict(id)
        if (!store.update(ownerId, id, version, details)) throw conflict(id)
        return get(ownerId, id)
    }

    fun delete(ownerId: Long, id: Long, version: Long) {
        locked(ownerId, id, version)
        if (!store.archive(ownerId, id, version)) throw conflict(id)
        if (!store.delete(ownerId, id, version)) throw conflict(id)
    }

    private fun locked(ownerId: Long, id: Long, version: Long): CalendarSnapshot {
        val previous = store.lock(ownerId, id) ?: throw EntityNotFoundException()
        if (previous.version != version) throw conflict(id)
        return previous
    }
    private fun requireOutfit(ownerId: Long, id: Long) {
        if (!store.outfitExists(ownerId, id)) throw EntityNotFoundException()
    }
    private fun conflict(id: Long) = VersionConflict("Calendar entry $id version conflict")
}
