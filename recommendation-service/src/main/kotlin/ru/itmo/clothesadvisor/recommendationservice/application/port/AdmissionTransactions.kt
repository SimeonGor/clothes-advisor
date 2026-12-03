package ru.itmo.clothesadvisor.recommendationservice.application.port

import ru.itmo.clothesadvisor.recommendationservice.domain.RecommendationCommand
import ru.itmo.clothesadvisor.recommendationservice.domain.ExistingRecommendation
import ru.itmo.clothesadvisor.recommendationservice.domain.RequestRetention

/** All operations in a transaction retain the shared retention lock through replay/rejection. */
internal interface AdmissionTransaction {
    suspend fun retention(command: RecommendationCommand): RequestRetention
    suspend fun insert(command: RecommendationCommand, traceparent: String?): Boolean
    suspend fun existing(command: RecommendationCommand): ExistingRecommendation
    suspend fun replay(command: RecommendationCommand)
}
internal interface AdmissionTransactions {
    suspend fun <T> within(action: suspend (AdmissionTransaction) -> T): T
}
