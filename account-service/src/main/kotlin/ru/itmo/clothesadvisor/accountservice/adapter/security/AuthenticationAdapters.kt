package ru.itmo.clothesadvisor.accountservice.adapter.security

import java.time.Clock
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.stereotype.Component
import ru.itmo.clothesadvisor.accountservice.application.port.AccessToken
import ru.itmo.clothesadvisor.accountservice.application.port.AccessTokens
import ru.itmo.clothesadvisor.accountservice.application.port.Passwords
import ru.itmo.clothesadvisor.accountservice.config.AuthenticationProperties
import ru.itmo.clothesadvisor.accountservice.config.JwtConfiguration

@Component
internal class ScheduledPasswords(private val passwords: PasswordService) : Passwords {
    override suspend fun encode(password: String): String = passwords.encode(password).awaitSingle()
    override suspend fun matches(password: String, passwordHash: String?): Boolean = passwords.matches(password, passwordHash).awaitSingle()
}

@Component
internal class JwtAccessTokens(
    private val encoder: JwtEncoder,
    private val clock: Clock,
    private val properties: AuthenticationProperties,
) : AccessTokens {
    override fun issue(userId: Long): AccessToken {
        val now = clock.instant()
        val claims = JwtClaimsSet.builder().issuer(JwtConfiguration.ISSUER)
            .audience(listOf(JwtConfiguration.AUDIENCE)).subject(userId.toString())
            .issuedAt(now).expiresAt(now.plus(properties.accessTokenTtl)).build()
        val token = encoder.encode(JwtEncoderParameters.from(
            JwsHeader.with(SignatureAlgorithm.RS256).build(), claims,
        )).tokenValue
        return AccessToken(token, properties.accessTokenTtl.seconds)
    }
}
