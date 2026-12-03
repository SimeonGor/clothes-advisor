package ru.itmo.clothesadvisor.application.port.calendar

import ru.itmo.clothesadvisor.application.calendar.CalendarDetails
import ru.itmo.clothesadvisor.application.calendar.CalendarSnapshot

internal interface CalendarStore {
    fun outfitExists(ownerId: Long, id: Long): Boolean
    fun create(ownerId: Long, details: CalendarDetails): CalendarSnapshot
    fun find(ownerId: Long, id: Long): CalendarSnapshot?
    fun lock(ownerId: Long, id: Long): CalendarSnapshot?
    fun archive(ownerId: Long, id: Long, version: Long): Boolean
    fun update(ownerId: Long, id: Long, version: Long, details: CalendarDetails): Boolean
    fun delete(ownerId: Long, id: Long, version: Long): Boolean
}
