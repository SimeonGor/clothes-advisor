package ru.itmo.clothesadvisor.application.wardrobe

/** A completed external read is returned only while the original access scope is still valid. */
internal suspend fun <T> guardedDownload(authorize: () -> Unit, download: suspend () -> T): T {
    authorize()
    val content = download()
    authorize()
    return content
}
