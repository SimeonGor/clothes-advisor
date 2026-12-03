package ru.itmo.clothesadvisor.accountservice.config

import java.time.Clock
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import ru.itmo.clothesadvisor.accountservice.application.*
import ru.itmo.clothesadvisor.accountservice.application.port.*

@Configuration(proxyBeanMethods = false)
internal class AccountUseCaseConfiguration {
    @Bean
    fun appUsers(users: Accounts, validation: AccountInputValidation, sessions: Sessions, transactions: AccountTransactions) =
        AppUsers(users, validation, sessions, transactions)

    @Bean
    fun adminUsers(users: Accounts, appUsers: AppUsers, transactions: AccountTransactions) = AdminUsers(users, appUsers, transactions)

    @Bean
    fun currentUser(users: AppUsers) = CurrentUser(users)

    @Bean
    fun userManagement(passwords: Passwords, admins: AdminUsers) = UserManagement(passwords, admins)

    @Bean
    fun manageAccess(grants: AccessGrants, users: AppUsers, currentUser: CurrentUser, transactions: AccountTransactions) =
        ManageAccess(grants, users, currentUser, transactions)

    @Bean
    fun accountAccess(users: Accounts, grants: AccessGrants) = AccountAccess(users, grants)

    @Bean
    fun credentials(users: Accounts, passwords: Passwords) = Credentials(users, passwords)

    @Bean
    fun authentication(credentials: Credentials, tokens: AccessTokens, clock: Clock, users: Accounts, sessions: Sessions,
                       properties: AuthenticationProperties, transactions: AccountTransactions) =
        Authentication(credentials, tokens, clock, users, sessions, properties.refreshTokenTtl, transactions)
}
