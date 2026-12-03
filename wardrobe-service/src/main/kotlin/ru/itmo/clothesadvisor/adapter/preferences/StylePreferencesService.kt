package ru.itmo.clothesadvisor.adapter.preferences

import jakarta.validation.ConstraintViolationException
import jakarta.validation.Validator
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.clothesadvisor.application.access.UserAccess
import ru.itmo.clothesadvisor.application.preferences.PreferenceDetails
import ru.itmo.clothesadvisor.application.preferences.PreferenceSnapshot
import ru.itmo.clothesadvisor.application.port.preferences.PreferencesStore
import ru.itmo.clothesadvisor.adapter.account.BlockingAccountClient
import ru.itmo.clothesadvisor.adapter.http.preferences.PutStylePreferencesRequest
import ru.itmo.clothesadvisor.adapter.http.preferences.StylePreferencesResponse
import ru.itmo.clothesadvisor.adapter.http.user.CurrentUser
import ru.itmo.clothesadvisor.adapter.persistence.preferences.StylePreferences
import ru.itmo.clothesadvisor.adapter.persistence.preferences.StylePreferencesHistory
import ru.itmo.clothesadvisor.adapter.persistence.preferences.StylePreferencesHistoryId
import ru.itmo.clothesadvisor.adapter.persistence.preferences.StylePreferencesHistoryRepository
import ru.itmo.clothesadvisor.adapter.persistence.preferences.StylePreferencesRepository
import ru.itmo.clothesadvisor.adapter.wardrobe.versioned

@Service
internal class StylePreferencesService(
    private val preferences: StylePreferencesRepository,
    private val history: StylePreferencesHistoryRepository,
    private val accounts: BlockingAccountClient,
    private val validator: Validator,
    transactionManager: PlatformTransactionManager,
) {
    private val transaction = TransactionTemplate(transactionManager)
    private val useCase = ru.itmo.clothesadvisor.application.preferences.StylePreferences(object : PreferencesStore {
        override fun find(ownerId: Long) = preferences.findByOwnerId(ownerId)?.snapshot()
        override fun create(ownerId: Long, details: PreferenceDetails) =
            preferences.create(ownerId, details.colors, details.avoidances, details.wishes)?.snapshot()
        override fun update(previous: PreferenceSnapshot, details: PreferenceDetails) =
            preferences.update(StylePreferences(previous.ownerId, details.colors, details.avoidances,
                details.wishes, previous.version, previous.createdAt, previous.modifiedAt))?.snapshot()
        override fun archive(previous: PreferenceSnapshot) {
            history.insert(StylePreferencesHistory(StylePreferencesHistoryId(previous.ownerId, previous.version),
                previous.details.colors, previous.details.avoidances, previous.details.wishes,
                previous.createdAt, previous.modifiedAt))
        }
    })

    fun get(user: CurrentUser): StylePreferencesResponse {
        requireOwner(user)
        return transaction.execute { useCase.get(user.id).toResponse() }
    }

    fun getForClient(stylistId: Long, ownerId: Long): StylePreferencesResponse {
        accounts.requireStylistAccess(stylistId, ownerId)
        return transaction.execute { useCase.get(ownerId).toResponse() }
    }

    fun put(user: CurrentUser, request: PutStylePreferencesRequest): StylePreferencesResponse {
        requireOwner(user)
        val violations = validator.validate(request)
        if (violations.isNotEmpty()) throw ConstraintViolationException(violations)

        return transaction.execute {
            versioned {
                useCase.put(user.id, request.version, request.preferredColorsAndMaterials,
                    request.avoidances, request.additionalWishes).toResponse()
            }
        }
    }

    private fun requireOwner(user: CurrentUser) {
        UserAccess.requireRole(user.role.name, "USER", "User role required")
    }

    private fun StylePreferences.snapshot() = PreferenceSnapshot(ownerId,
        PreferenceDetails(preferredColorsAndMaterials, avoidances, additionalWishes), version, createdAt, modifiedAt)

    private fun PreferenceSnapshot.toResponse() = StylePreferencesResponse(
        details.colors, details.avoidances, details.wishes, version, createdAt, modifiedAt,
    )
}
