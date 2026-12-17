/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.server.common.security;

import de.splatgames.parison.server.identity.account.service.signin.AccountUserDetailsService;
import de.splatgames.parison.server.identity.account.service.signin.TokenService;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;

/**
 * The security rules of the server.
 *
 * <h2>Who may call what</h2>
 * <ul>
 *   <li>Public: the shell and its assets, {@code GET /api/v1/system}, the published schemas below
 *       {@code GET /api/v1/schemas/}, the legal notices ({@code GET /api/v1/legal/notices} and below it,
 *       {@code GET /api/v1/legal/parison}, {@code GET /api/v1/legal/security},
 *       {@code GET /api/v1/legal/modules} with the license texts below it and {@code /.well-known/security.txt}),
 *       the legal index {@code GET /api/v1/legal}, the operator's documents below {@code GET /api/v1/legal/documents/}
 *       (each document says whether it is readable without signing in) and {@code GET /api/v1/legal/agents},
 *       {@code /api/v1/setup},
 *       {@code /api/v1/session} (login, status) and below it the second step of signing in, passkey sign-in and
 *       confirming it is you (each endpoint checks the waiting step or the signed-in person it needs),
 *       {@code /api/v1/sign-in} (what the sign-in page offers) and below it the sign-in through providers (a
 *       sign-in kept in the browser's session is what makes a provider's answer acceptable; connecting and testing
 *       check the signed-in person), and the providers' back-channel logout, which needs no CSRF token because the
 *       provider calls it without a browser and its signed logout token is the credential,
 *       {@code /api/v1/links/**} (the pages invitation and reset links open, where the link's token is the
 *       credential, and the sign-in page's forgotten password), the OpenAPI document and the Swagger UI.</li>
 *   <li>Every other {@code /api} endpoint needs a logged-in user; the services check roles and project
 *       membership.</li>
 *   <li>The files of module UIs below {@code /modules/} and the development endpoints below {@code /dev/} need a
 *       logged-in user too: a module's code is part of what a member of the installation may see, not of the
 *       public shell.</li>
 * </ul>
 * The asynchronous dispatch that continues an already authorized streaming response, such as the development
 * events, is not checked again.
 *
 * <h2>Agents</h2>
 * The sign-in of AI agents ({@code /oauth2/**}, {@code /.well-known/oauth-authorization-server}) and the agents'
 * endpoint ({@code /mcp}, {@code /.well-known/oauth-protected-resource}) have filter chains of their own, ordered
 * before this one ({@link de.splatgames.parison.server.identity.agent.authorization.AgentAuthorizationConfiguration}).
 * This chain never sees those paths, so neither a session nor a personal API token is ever checked at the agents'
 * endpoint, and the agents' tokens, which start with {@code mcp_}, are unknown to {@link ApiTokenFilter} and refused
 * on every {@code /api} endpoint.
 *
 * <h2>How requests log in</h2>
 * Browsers log in at {@code POST /api/v1/session}; the session lives in the database and is identified by an
 * HttpOnly cookie. Changing requests of a browser need the CSRF token: the server sets the cookie
 * {@code XSRF-TOKEN}, the shell sends its value as {@code X-XSRF-TOKEN}. The shell also names the person a request is
 * made for, and {@link PersonGate} refuses it under somebody else's session. Tools send a personal API token as
 * {@code Authorization: Bearer ...}; such requests need no CSRF token, because no browser sends that header on its
 * own. That exemption is safe only because a bearer request is never authorized by a session: a valid token replaces
 * the session's login for the request, and an invalid one is answered with {@code 401} before any endpoint runs; see
 * {@link ApiTokenFilter}. A browser session ends after {@code parison.session.max-lifetime} (30 days) however busy
 * it is ({@link SessionLifetime}), besides the idle timeout.
 *
 * <p>Every answer but the Swagger UI's and the module files' (which carry their own policy, or none for scripts)
 * carries the shell's Content-Security-Policy ({@link ShellPolicy}), so a script that found its way into a page
 * cannot run.
 *
 * <h2>Passwords</h2>
 * New passwords are hashed with PBKDF2-HMAC-SHA256 (Spring Security's 2022 parameters: 310,000 iterations, a 16-byte
 * salt), which reads the whole password, however long. Hashes are stored with their format's name in front, so stored
 * bcrypt hashes still verify, and the first sign-in with one replaces it with a PBKDF2 hash.
 *
 * <h2>Cookies and headers</h2>
 * When the server's public address is {@code https}, {@link SecureRequests} marks every request secure, so the session
 * and CSRF cookies carry {@code Secure} and browsers send them only over TLS, even when a proxy in front ends TLS.
 * Pages send {@code Referrer-Policy: same-origin}, so the token in an invitation link never leaves the server in a
 * {@code Referer} header.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {

    /**
     * The name the current password format is stored under.
     */
    public static final String PASSWORD_FORMAT = "pbkdf2@SpringSecurity_v5_8";

    /**
     * The order of Spring Security's filter chain among the servlet filters (Spring Boot's default); the session
     * store's filter runs well before it.
     */
    static final int SECURITY_FILTER_ORDER = -100;

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public SecurityConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the password encoder: PBKDF2 for new passwords; PBKDF2 and bcrypt for checking.
     *
     * @return the delegating password encoder
     */
    @NotNull
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new DelegatingPasswordEncoder(PASSWORD_FORMAT, Map.of(
                PASSWORD_FORMAT, Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8(),
                "bcrypt", new BCryptPasswordEncoder()));
    }

    /**
     * Returns the authentication manager that checks usernames and passwords, and upgrades old hashes.
     *
     * @param users           the accounts, which also store upgraded hashes
     * @param passwordEncoder checks passwords
     * @return the manager
     */
    @NotNull
    @Bean
    public AuthenticationManager authenticationManager(@NotNull final AccountUserDetailsService users,
                                                       @NotNull final PasswordEncoder passwordEncoder) {
        final DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(passwordEncoder);
        provider.setUserDetailsPasswordService(users);
        return new ProviderManager(provider);
    }

    /**
     * Returns where logged-in browsers keep their security context: the HTTP session.
     *
     * @return the repository
     */
    @NotNull
    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /**
     * Registers {@link SecureRequests} before every other filter, the session filter included.
     *
     * @param settings knows the public address
     * @return the registration
     */
    @NotNull
    @Bean
    public FilterRegistrationBean<SecureRequests> secureRequests(@NotNull final ServerSettings settings) {
        final FilterRegistrationBean<SecureRequests> registration = new FilterRegistrationBean<>(
                new SecureRequests(settings));
        registration.setOrder(Integer.MIN_VALUE);
        return registration;
    }

    /**
     * Registers {@link SessionLifetime} after the session store and right before the security filters.
     *
     * <p>The filter compares with the system clock, which is the clock the session store stamps sessions with.
     *
     * @param lifetime the longest a browser session lives, from {@code parison.session.max-lifetime}
     * @return the registration
     */
    @NotNull
    @Bean
    public FilterRegistrationBean<SessionLifetime> sessionLifetime(
            @NotNull @Value("${" + SessionLifetime.PROPERTY + ":30d}") final Duration lifetime) {
        final FilterRegistrationBean<SessionLifetime> registration = new FilterRegistrationBean<>(
                new SessionLifetime(lifetime, Clock.systemUTC()));
        registration.setOrder(SECURITY_FILTER_ORDER - 1);
        return registration;
    }

    /**
     * Returns the filter chain with the rules described on {@link SecurityConfiguration}.
     *
     * @param http                      the builder
     * @param tokens                    checks API tokens
     * @param securityContextRepository where sessions keep the login
     * @return the filter chain
     * @throws Exception if the builder fails
     */
    @NotNull
    @Bean
    public SecurityFilterChain securityFilterChain(@NotNull final HttpSecurity http,
                                                   @NotNull final TokenService tokens,
                                                   @NotNull final SecurityContextRepository securityContextRepository)
            throws Exception {
        final ProblemResponses problems = new ProblemResponses();
        http
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/system", "/api/v1/schemas/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/legal/notices", "/api/v1/legal/notices/**",
                                "/api/v1/legal/parison", "/api/v1/legal/security", "/api/v1/legal/modules",
                                "/api/v1/legal/modules/*/texts/*",
                                "/api/v1/legal", "/api/v1/legal/documents/**", "/api/v1/legal/agents").permitAll()
                        .requestMatchers("/api/v1/setup", "/api/v1/session", "/api/v1/session/**", "/api/v1/sign-in",
                                "/api/v1/sign-in/**", "/api/v1/links/**")
                        .permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .requestMatchers("/modules/**", "/dev/**").authenticated()
                        .anyRequest().permitAll())
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .csrf(csrf -> csrf.spa().ignoringRequestMatchers(ApiTokenFilter::hasBearerToken)
                        .ignoringRequestMatchers("/api/v1/sign-in/providers/*/back-channel-logout"))
                .headers(headers -> headers.referrerPolicy(referrer -> referrer.policy(
                        ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN))
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(request -> !request
                                .getRequestURI().startsWith("/swagger-ui") && !request.getRequestURI()
                                .startsWith("/modules/"), new StaticHeadersWriter(
                                        "Content-Security-Policy", ShellPolicy.forClassPath()))))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .addFilterBefore(new PersonGate(), CsrfFilter.class)
                .addFilterBefore(new ImportUploadGate(problems), CsrfFilter.class)
                .addFilterBefore(new ApiTokenFilter(tokens), AnonymousAuthenticationFilter.class);
        return http.build();
    }
}
