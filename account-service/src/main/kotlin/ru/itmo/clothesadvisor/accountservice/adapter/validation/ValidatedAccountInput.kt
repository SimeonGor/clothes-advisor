package ru.itmo.clothesadvisor.accountservice.adapter.validation

import jakarta.validation.ConstraintViolationException
import jakarta.validation.Validator
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.stereotype.Component
import ru.itmo.clothesadvisor.accountservice.application.port.AccountInputValidation

@Component
internal class ValidatedAccountInput(private val validator: Validator) : AccountInputValidation {
    override fun validateNewUser(login: String, passwordHash: String) {
        val violations = validator.validate(NewUserInput(login, passwordHash))
        if (violations.isNotEmpty()) throw ConstraintViolationException(violations)
    }
}

internal class NewUserInput(
    @field:NotBlank @field:Size(max = 100) val login: String,
    @field:NotBlank val passwordHash: String,
)
