package ru.itmo.clothesadvisor.accountservice.config

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus
import tools.jackson.core.JsonParser
import tools.jackson.core.JsonToken
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.ValueDeserializer
import tools.jackson.databind.module.SimpleModule

@Configuration(proxyBeanMethods = false)
internal class AccountJsonConfiguration {
    @Bean
    fun accountEnums() = JsonMapperBuilderCustomizer { builder ->
        builder.addModule(SimpleModule()
            .addDeserializer(UserRole::class.java, StringEnumDeserializer(UserRole::class.java, UserRole::valueOf))
            .addDeserializer(UserStatus::class.java, StringEnumDeserializer(UserStatus::class.java, UserStatus::valueOf)))
    }
}

private class StringEnumDeserializer<T : Enum<T>>(
    private val type: Class<T>,
    private val decode: (String) -> T,
) : ValueDeserializer<T>() {
    override fun deserialize(parser: JsonParser, context: DeserializationContext): T {
        if (parser.currentToken() != JsonToken.VALUE_STRING) {
            return context.reportInputMismatch(type, "Expected enum name as a string")
        }
        return try {
            decode(parser.getString())
        } catch (_: IllegalArgumentException) {
            context.reportInputMismatch(type, "Unknown enum name")
        }
    }
}
