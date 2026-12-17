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

package de.splatgames.parison.server.identity.agent.authorization;

import de.splatgames.parison.server.identity.agent.authorization.client.ClientRegistrationPolicy;
import de.splatgames.parison.server.identity.agent.authorization.client.PublicClientRefresh;
import de.splatgames.parison.server.identity.agent.authorization.client.RegistrationLimit;
import de.splatgames.parison.server.identity.agent.authorization.consent.ConsentGate;
import de.splatgames.parison.server.identity.agent.authorization.resource.AgentBearerAuthentication;
import de.splatgames.parison.server.identity.agent.authorization.token.AgentTokenGenerator;
import de.splatgames.parison.server.identity.agent.authorization.token.HashedAuthorizationService;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.session.DisableEncodeUrlFilter;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Signs agents in and lets them in at the agents' endpoint: the OAuth 2.1 authorization server and the protected
 * resource, each in a filter chain of its own, ordered before the rest of the server's rules.
 *
 * <h2>The authorization server</h2>
 * Spring's authorization server on the endpoints of {@link AgentEndpoints}: metadata (RFC 8414) announcing only the
 * code flow with PKCE {@code S256}, refresh tokens, the {@code iss} response parameter (RFC 9207) and, while it is
 * switched on, self-registration (RFC 7591, {@link ClientRegistrationPolicy}). Authorization requests are checked by
 * {@link AuthorizationRequestPolicy}; a person who is not signed in goes to the shell's login and comes back
 * ({@link LoginRedirect}); every sign-in asks for consent on the shell's consent page ({@link ConsentGate}); answers
 * carry the issuer ({@link IssuerResponses}). Tokens are opaque and prefixed ({@link AgentTokenGenerator}); clients,
 * sign-ins and tokens are kept in the database by Spring's JDBC services. Token introspection is closed: nothing
 * outside this process needs it, and it would tell a client about tokens of others. OpenID Connect is off.
 *
 * <h2>The agents' endpoint</h2>
 * {@code /mcp} accepts nothing but a bearer agent credential, checked on every request by
 * {@link AgentBearerAuthentication}: no session, no cookie, no CSRF token, no personal API token. A refused request
 * gets {@code 401} with {@code WWW-Authenticate} naming the resource's metadata (RFC 9728), which lists this server
 * as its authorization server.
 *
 * <p>Both chains see the public address an administrator set as the request's own ({@link PublicOrigin}).
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class AgentAuthorizationConfiguration {

    /**
     * The order of the authorization server's chain, before the agents' endpoint and the rest of the server.
     */
    static final int AUTHORIZATION_SERVER_ORDER = 1;

    /**
     * The order of the agents' endpoint's chain, before the rest of the server.
     */
    static final int ENDPOINT_ORDER = 2;

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public AgentAuthorizationConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the store of registered clients.
     *
     * @param jdbc the database
     * @return the store
     */
    @NotNull
    @Bean
    public RegisteredClientRepository registeredClientRepository(@NotNull final JdbcTemplate jdbc) {
        return new JdbcRegisteredClientRepository(jdbc);
    }

    /**
     * Returns the store of sign-ins and their tokens, which keeps credentials only as hashes.
     *
     * @param jdbc             the database
     * @param client           the database, for what is kept beside the sign-ins
     * @param clients          the registered clients
     * @param events           records ended sign-ins
     * @param pendingPerPerson the most sign-ins one person may have waiting for consent, from
     *                         {@code parison.agents.pending-sign-ins-per-person}
     * @param transactions     runs each refresh's rotation in one transaction
     * @return the store
     */
    @NotNull
    @Bean
    public OAuth2AuthorizationService oauth2AuthorizationService(
            @NotNull final JdbcTemplate jdbc,
            @NotNull final JdbcClient client,
            @NotNull final RegisteredClientRepository clients,
            @NotNull final SignInEvents events,
            @Value("${parison.agents.pending-sign-ins-per-person:10}") final int pendingPerPerson,
            @NotNull final PlatformTransactionManager transactions) {
        return new HashedAuthorizationService(new JdbcOAuth2AuthorizationService(jdbc, clients), client, events,
                pendingPerPerson, transactions);
    }

    /**
     * Returns the store of consents, which keeps none.
     *
     * @return the store
     */
    @NotNull
    @Bean
    public OAuth2AuthorizationConsentService oauth2AuthorizationConsentService() {
        return new ConsentGate.NotStored();
    }

    /**
     * Returns the authorization server's settings: Spring's endpoint paths, the issuer taken from the request, which
     * {@link PublicOrigin} turns into the public address where one is set.
     *
     * @return the settings
     */
    @NotNull
    @Bean
    public AuthorizationServerSettings authorizationServerSettings() {
        return AuthorizationServerSettings.builder().build();
    }

    /**
     * Returns the authorization server's filter chain.
     *
     * @param http           the builder
     * @param settings       the server's settings
     * @param clients        the registered clients
     * @param authorizations the sign-ins and tokens
     * @param consents       the consents, none kept
     * @param liveness       tells whether a connection may act
     * @param contexts       where browser sign-ins keep their login, shared with the rest of the server
     * @param events         records refusals and ended sign-ins
     * @param registrations  the most clients one address may register in an hour, from
     *                       {@code parison.agents.registrations-per-hour}
     * @return the chain
     * @throws Exception if the builder fails
     */
    @NotNull
    @Bean
    @Order(AUTHORIZATION_SERVER_ORDER)
    public SecurityFilterChain agentAuthorizationServerChain(
            @NotNull final HttpSecurity http,
            @NotNull final ServerSettings settings,
            @NotNull final RegisteredClientRepository clients,
            @NotNull final OAuth2AuthorizationService authorizations,
            @NotNull final OAuth2AuthorizationConsentService consents,
            @NotNull final ConnectionLiveness liveness,
            @NotNull final SecurityContextRepository contexts,
            @NotNull final SignInEvents events,
            @Value("${parison.agents.registrations-per-hour:30}") final int registrations) throws Exception {
        final IssuerResponses responses = new IssuerResponses();
        final ClientRegistrationPolicy registration = new ClientRegistrationPolicy(settings, events);
        final RequestMatcher authorize = PathPatternRequestMatcher.withDefaults().matcher(AgentEndpoints.AUTHORIZE);
        http.oauth2AuthorizationServer(server -> {
            http.securityMatcher(new OrRequestMatcher(server.getEndpointsMatcher(),
                    PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, AgentEndpoints.SERVER_METADATA)));
            server.registeredClientRepository(clients)
                    .authorizationService(authorizations)
                    .authorizationConsentService(consents)
                    .tokenGenerator(new AgentTokenGenerator(liveness, settings))
                    .authorizationServerMetadataEndpoint(metadata -> metadata.authorizationServerMetadataCustomizer(
                            builder -> builder
                                    .codeChallengeMethods(methods -> replace(methods, List.of("S256")))
                                    .grantTypes(types -> replace(types, List.of("authorization_code",
                                            "refresh_token")))
                                    .responseTypes(types -> replace(types, List.of("code")))
                                    .scopes(scopes -> replace(scopes, AgentEndpoints.SCOPES))
                                    .tokenEndpointAuthenticationMethods(methods -> replace(methods, List.of("none",
                                            "client_secret_basic", "client_secret_post")))
                                    .claim("authorization_response_iss_parameter_supported", true)
                                    .claims(claims -> {
                                        claims.remove("introspection_endpoint");
                                        claims.remove("introspection_endpoint_auth_methods_supported");
                                        claims.remove("jwks_uri");
                                        if (!settings.agents().agentsEnabled()
                                                || !settings.agents().dynamicRegistration()) {
                                            claims.remove("registration_endpoint");
                                        }
                                    })))
                    .authorizationEndpoint(endpoint -> endpoint
                            .consentPage(AgentEndpoints.CONSENT_PAGE)
                            .authorizationResponseHandler(responses)
                            .errorResponseHandler(responses)
                            .authorizationCodeRequestAuthenticationValidator(new AuthorizationRequestPolicy(settings))
                            .authenticationProviders(providers -> providers.forEach(provider -> {
                                if (provider
                                        instanceof final OAuth2AuthorizationCodeRequestAuthenticationProvider ask) {
                                    ask.setAuthorizationConsentRequired(ConsentGate.ALWAYS);
                                }
                                if (provider instanceof final OAuth2AuthorizationConsentAuthenticationProvider answer) {
                                    answer.setAuthorizationConsentCustomizer(ConsentGate.customizer(liveness));
                                }
                            })))
                    .clientRegistrationEndpoint(endpoint -> endpoint
                            .openRegistrationAllowed(true)
                            .authenticationProviders(providers -> providers.forEach(provider -> {
                                if (provider instanceof final OAuth2ClientRegistrationAuthenticationProvider register) {
                                    register.setAuthenticationValidator(registration.validator());
                                    register.setRegisteredClientConverter(ClientRegistrationPolicy.converter());
                                }
                            })))
                    .clientAuthentication(client -> client
                            .authenticationConverter(new PublicClientRefresh.Converter())
                            .authenticationProvider(new PublicClientRefresh.Provider(clients)));
        });
        http.authorizeHttpRequests(requests -> requests
                        .requestMatchers(AgentEndpoints.INTROSPECT).denyAll()
                        .requestMatchers(AgentEndpoints.SERVER_METADATA, AgentEndpoints.REGISTER).permitAll()
                        .anyRequest().authenticated())
                .securityContext(context -> context.securityContextRepository(contexts))
                .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(new LoginRedirect(),
                        authorize))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .addFilterBefore(new PublicOrigin(settings), DisableEncodeUrlFilter.class)
                .addFilterAfter(new RegistrationLimit(registrations, events), PublicOrigin.class);
        return http.build();
    }

    /**
     * Returns the agents' endpoint's filter chain.
     *
     * @param http           the builder
     * @param settings       the server's settings
     * @param authorizations the sign-ins and tokens
     * @param liveness       tells whether a connection may act
     * @param events         records refused credentials
     * @return the chain
     * @throws Exception if the builder fails
     */
    @NotNull
    @Bean
    @Order(ENDPOINT_ORDER)
    public SecurityFilterChain agentEndpointChain(@NotNull final HttpSecurity http,
                                                  @NotNull final ServerSettings settings,
                                                  @NotNull final OAuth2AuthorizationService authorizations,
                                                  @NotNull final ConnectionLiveness liveness,
                                                  @NotNull final SignInEvents events) throws Exception {
        final BearerTokenAuthenticationEntryPoint challenge = new BearerTokenAuthenticationEntryPoint();
        challenge.setResourceMetadataParameterResolver(request -> PublicOrigin.served(settings, request)
                + AgentEndpoints.RESOURCE_METADATA + AgentEndpoints.MCP);
        http.securityMatcher(AgentEndpoints.MCP, AgentEndpoints.MCP + "/**", AgentEndpoints.RESOURCE_METADATA,
                        AgentEndpoints.RESOURCE_METADATA + "/**")
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, AgentEndpoints.RESOURCE_METADATA,
                                AgentEndpoints.RESOURCE_METADATA + "/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resource -> resource
                        .authenticationManagerResolver(new AgentBearerAuthentication(authorizations, liveness,
                                settings, events))
                        .authenticationEntryPoint(challenge)
                        .protectedResourceMetadata(metadata -> metadata.protectedResourceMetadataCustomizer(
                                builder -> builder
                                        .claims(AgentAuthorizationConfiguration::issuerOf)
                                        .scopes(scopes -> replace(scopes, AgentEndpoints.SCOPES))
                                        .bearerMethods(methods -> replace(methods, List.of("header")))
                                        .resourceName("Parison")
                                        .tlsClientCertificateBoundAccessTokens(false))))
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.securityContextRepository(
                        new RequestAttributeSecurityContextRepository()))
                .csrf(csrf -> csrf.disable())
                .requestCache(cache -> cache.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .addFilterBefore(new PublicOrigin(settings), DisableEncodeUrlFilter.class);
        return http.build();
    }

    /**
     * Names the authorization server of a protected resource's metadata: the origin of the resource itself, which
     * {@link PublicOrigin} made the public address, or left the local address a request came through.
     *
     * @param claims the metadata's claims, with the resource already set
     */
    private static void issuerOf(@NotNull final Map<String, Object> claims) {
        final String resource = String.valueOf(claims.get("resource"));
        final int path = resource.indexOf('/', resource.indexOf("://") + 3);
        claims.put("authorization_servers", List.of(path < 0 ? resource : resource.substring(0, path)));
    }

    /**
     * Replaces the contents of a list.
     *
     * @param list   the list
     * @param values the new contents
     */
    private static void replace(@NotNull final List<String> list, @NotNull final List<String> values) {
        list.clear();
        list.addAll(values);
    }
}
