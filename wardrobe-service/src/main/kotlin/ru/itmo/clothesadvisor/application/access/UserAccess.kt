package ru.itmo.clothesadvisor.application.access

import ru.itmo.clothesadvisor.domain.AccessDeniedException

internal object UserAccess {
    fun requireActive(status: String) {
        if (status == "BLOCKED") throw AccessDeniedException()
    }

    fun requireRole(actual: String, expected: String, message: String = "Access denied") {
        if (actual != expected) throw AccessDeniedException(message)
    }
}
