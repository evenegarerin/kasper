package de.progeek.kasper.security

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.context.SecurityContextHolderFilter
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    fun passwordEncoder(): PasswordEncoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8()

    @Bean
    fun securityContextRepository(): SecurityContextRepository = HttpSessionSecurityContextRepository()

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        securityContextRepository: SecurityContextRepository,
        errorHandler: JsonSecurityErrorHandler,
        credentialVersions: CredentialVersions,
    ): SecurityFilterChain {
        val scanIngest = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/scans")
        val unsubscribe = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/unsubscribe")
        val oneClickUnsubscribe = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/unsubscribe/one-click")

        http
            .authorizeHttpRequests {
                it
                    .requestMatchers(scanIngest, unsubscribe, oneClickUnsubscribe).permitAll()
                    .requestMatchers("/api/auth/**", "/api/csrf", "/api/hook", "/hook/**", "/error").permitAll()
                    .requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                    .requestMatchers("/api/**").authenticated()
                    .anyRequest().authenticated()
            }
            .csrf {
                it.spa()
                it.ignoringRequestMatchers(scanIngest, unsubscribe, oneClickUnsubscribe)
            }
            .addFilterAfter(CredentialVersionFilter(credentialVersions), SecurityContextHolderFilter::class.java)
            .addFilterAfter(CsrfCookieFilter(), BasicAuthenticationFilter::class.java)
            .securityContext { it.securityContextRepository(securityContextRepository) }
            .requestCache { it.disable() }
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .logout {
                it.logoutUrl("/api/auth/logout")
                it.logoutSuccessHandler(HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
            }
            .exceptionHandling {
                it.authenticationEntryPoint(errorHandler)
                it.accessDeniedHandler(errorHandler)
            }
        return http.build()
    }
}
