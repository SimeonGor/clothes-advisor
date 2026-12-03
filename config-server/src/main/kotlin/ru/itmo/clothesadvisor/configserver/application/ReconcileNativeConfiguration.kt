package ru.itmo.clothesadvisor.configserver.application

internal class ReconcileNativeConfiguration(
    private val readFingerprint: (String) -> Map<String, String>,
    private val publishRefresh: (String) -> Unit,
    private val reportPublished: (String) -> Unit,
    private val reportFailure: (String, String, Exception) -> Unit,
) {
    private val published = mutableMapOf<String, Map<String, String>>()

    fun reconcile() {
        for (service in listOf("recommendation-service", "wardrobe-service")) {
            var stage = "read repository"
            try {
                val fingerprint = readFingerprint(service)
                if (fingerprint != published[service]) {
                    stage = "publish refresh"
                    publishRefresh(service)
                    // Retain only successfully published snapshots; failed sends retry on the next scan.
                    published[service] = fingerprint
                    reportPublished(service)
                }
            } catch (failure: Exception) {
                reportFailure(service, stage, failure)
            }
        }
    }
}
