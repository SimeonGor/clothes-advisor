package ru.itmo.clothesadvisor.recommendationservice.application

import ru.itmo.clothesadvisor.recommendationservice.domain.RecommendationCommand
import ru.itmo.clothesadvisor.recommendationservice.domain.AdmissionDecision
import ru.itmo.clothesadvisor.recommendationservice.application.port.AdmissionTransaction
import ru.itmo.clothesadvisor.recommendationservice.application.port.AdmissionTransactions

internal class AdmitRecommendation(private val transactions: AdmissionTransactions) {
    suspend fun accept(command: RecommendationCommand, traceparent: String?): AdmissionDecision =
        invalid(command) ?: transactions.within { accept(it, command, traceparent) }

    suspend fun deliver(command: RecommendationCommand, traceparent: String?, reject: suspend (AdmissionDecision) -> Unit) =
        transactions.within { transaction ->
            when (val decision = accept(transaction, command, traceparent)) {
                AdmissionDecision.ACCEPTED -> Unit
                AdmissionDecision.DUPLICATE -> transaction.replay(command)
                else -> reject(decision)
            }
        }

    private suspend fun accept(transaction: AdmissionTransaction, command: RecommendationCommand, traceparent: String?): AdmissionDecision {
        invalid(command)?.let { return it }
        val retention = transaction.retention(command).decision(command.requestMonth)
        if (retention != AdmissionDecision.ACCEPTED) return retention
        if (transaction.insert(command, traceparent)) return AdmissionDecision.ACCEPTED
        return if (transaction.existing(command).matches(command)) AdmissionDecision.DUPLICATE else AdmissionDecision.INPUT_CONFLICT
    }

    private fun invalid(command: RecommendationCommand): AdmissionDecision? = when {
        command.inputVersion != 1 -> AdmissionDecision.UNSUPPORTED_INPUT_VERSION
        !command.validForAdmission() -> AdmissionDecision.INVALID_INPUT
        else -> null
    }
}
