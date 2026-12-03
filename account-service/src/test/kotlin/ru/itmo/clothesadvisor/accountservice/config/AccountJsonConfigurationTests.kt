package ru.itmo.clothesadvisor.accountservice.config

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.itmo.clothesadvisor.accountservice.domain.user.UserRole
import ru.itmo.clothesadvisor.accountservice.domain.user.UserStatus
import tools.jackson.databind.exc.MismatchedInputException
import tools.jackson.databind.json.JsonMapper

internal class AccountJsonConfigurationTests {
    private val mapper = JsonMapper.builder().also { AccountJsonConfiguration().accountEnums().customize(it) }.build()

    @Test
    fun `role and status accept only exact names and keep serialization stable`() {
        // given / when / then
        for (role in UserRole.entries) {
            assertThat(mapper.readValue("\"${role.name}\"", UserRole::class.java)).isEqualTo(role)
            assertThat(mapper.writeValueAsString(role)).isEqualTo("\"${role.name}\"")
        }
        for (status in UserStatus.entries) {
            assertThat(mapper.readValue("\"${status.name}\"", UserStatus::class.java)).isEqualTo(status)
            assertThat(mapper.writeValueAsString(status)).isEqualTo("\"${status.name}\"")
        }
    }

    @Test
    fun `ordinals numeric strings wrong case and non strings cannot select role or status`() {
        // given
        for (type in listOf(UserRole::class.java, UserStatus::class.java)) {
            for (json in listOf("0", "1", "0.0", "\"0\"", "\"1\"", "true", "[]", "{}", "\"user\"", "\"active\"", "\"UNKNOWN\"")) {
                // when / then
                assertThatThrownBy { mapper.readValue(json, type) }.isInstanceOf(MismatchedInputException::class.java)
            }
        }
    }
}
