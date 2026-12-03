package ru.itmo.clothesadvisor.observability

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException
import java.util.Collections
import java.util.IdentityHashMap

object FailureDiagnostics {
    // Exception messages may contain entire records, prompts, credentials or signed photo URLs.
    fun describe(failure: Throwable): String = describe(failure) { null }

    internal fun describe(failure: Throwable, knownReason: (Throwable) -> String?): String {
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        val causes = generateSequence(failure) { it.cause }.takeWhile { seen.add(it) }.take(16).toList()
        val root = causes.last()
        val reason = causes.asReversed().firstNotNullOfOrNull { knownReason(it) ?: ioReason(it) }
        val location = root.stackTrace.firstOrNull()?.takeIf { className.matches(it.className) }
            ?.let { " at ${it.className}:${it.lineNumber}" }.orEmpty()
        return causes.joinToString(" -> ") { it.javaClass.simpleName } +
            (reason?.let { ": $it" } ?: ": exception message withheld") + location
    }

    private val className = Regex("[a-zA-Z_$][a-zA-Z0-9_$.]*")

    private fun ioReason(failure: Throwable): String? = when (failure) {
        is ConnectException -> "connection failed"
        is SocketTimeoutException -> "socket timed out"
        is UnknownHostException -> "host lookup failed"
        is AccessDeniedException -> "filesystem access denied"
        is NoSuchFileException -> "file or directory missing"
        is IOException -> "I/O operation failed"
        else -> null
    }
}
