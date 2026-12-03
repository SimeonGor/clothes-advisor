package ru.itmo.clothesadvisor.adapter.http.ai

import java.net.URI
import java.util.UUID
import org.springframework.dao.DataAccessException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.transaction.TransactionException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import ru.itmo.clothesadvisor.application.ai.QueueFull
import ru.itmo.clothesadvisor.adapter.http.ApiErrorResponse
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser
import ru.itmo.clothesadvisor.domain.EntityNotFoundException
import ru.itmo.clothesadvisor.domain.access.AccountUnavailableException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionFailure
import ru.itmo.clothesadvisor.adapter.ai.AiJobService
import ru.itmo.clothesadvisor.adapter.http.blockingCall

@RestController
internal class AiJobController(private val jobs: AiJobService) : AiJobApi {
    override fun outfit(
        user: CurrentUser, request: CreateAiOutfitRequest,
        key: String?,
    ) = accepted { jobs.outfit(user.id, request, key) }

    override fun replacement(
        user: CurrentUser, id: Long,
        request: CreateAiOutfitReplacementRequest,
        key: String?,
    ) = accepted { jobs.replacement(user.id, id, request, key) }

    override fun capsule(
        user: CurrentUser, request: CreateAiCapsuleRequest,
        key: String?,
    ) = accepted { jobs.capsule(user.id, request, key) }

    override fun get(user: CurrentUser, jobId: UUID) =
        blockingCall { jobs.get(user, jobId) }

    override fun list(
        user: CurrentUser,
        page: Int,
        size: Int,
    ) = blockingCall { jobs.list(user, page, size) }.map { (jobs, count) ->
        ResponseEntity.ok().header("X-Total-Count", count.toString()).body(jobs)
    }

    private fun accepted(action: () -> JobAccepted) = blockingCall(action).map {
        ResponseEntity.accepted().location(URI("/api/v2/me/ai-jobs/${it.jobId}")).body(it)
    }

    @ExceptionHandler(AiSelectionException::class)
    fun selection(error: AiSelectionException) = when (error.failure) {
        AiSelectionFailure.INVALID_REQUEST -> failure(400, "invalid_request")
        AiSelectionFailure.SOURCE_CHANGED -> failure(409, "source_changed")
        else -> failure(503, "ai_unavailable")
    }

    @ExceptionHandler(EntityNotFoundException::class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    fun notFound() = ApiErrorResponse("not_found")

    @ExceptionHandler(QueueFull::class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    fun full() = ApiErrorResponse("ai_queue_full")

    @ExceptionHandler(AccountUnavailableException::class, DataAccessException::class, TransactionException::class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    fun unavailable() = ApiErrorResponse("ai_unavailable")

    private fun failure(status: Int, code: String) = ResponseEntity.status(status).body(ApiErrorResponse(code))
}
