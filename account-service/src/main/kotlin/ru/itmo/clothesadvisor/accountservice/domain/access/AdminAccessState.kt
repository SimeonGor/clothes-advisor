package ru.itmo.clothesadvisor.accountservice.domain.access

internal data class AdminAccessState(val adminAllowed: Boolean, val ownerExists: Boolean)
