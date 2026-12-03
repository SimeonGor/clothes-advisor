package ru.itmo.clothesadvisor.domain

internal class AccessDeniedException(message: String = "Access denied") : RuntimeException(message)
