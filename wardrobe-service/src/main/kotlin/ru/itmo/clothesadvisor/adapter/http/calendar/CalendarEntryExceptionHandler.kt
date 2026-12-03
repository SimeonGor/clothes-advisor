package ru.itmo.clothesadvisor.adapter.http.calendar

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice
import ru.itmo.clothesadvisor.adapter.calendar.InvalidCalendarRangeException

@RestControllerAdvice(assignableTypes = [CalendarEntryController::class])
internal class CalendarEntryExceptionHandler {
    @ExceptionHandler(InvalidCalendarRangeException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun invalid() = Unit

    @ExceptionHandler(OptimisticLockingFailureException::class, DataIntegrityViolationException::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun conflict() = Unit
}
