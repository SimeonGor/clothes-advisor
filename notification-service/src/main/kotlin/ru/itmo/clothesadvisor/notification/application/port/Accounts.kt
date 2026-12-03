package ru.itmo.clothesadvisor.notification.application.port

internal interface Accounts {
    suspend fun requireActive(subject: Long): Long
}

internal class AccountNotFound : RuntimeException()
internal class AccountBlocked : RuntimeException()
internal class AccountUnavailable : RuntimeException()
