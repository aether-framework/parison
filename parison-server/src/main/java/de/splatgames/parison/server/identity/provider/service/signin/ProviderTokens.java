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

package de.splatgames.parison.server.identity.provider.service.signin;

import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderRepository;
import de.splatgames.parison.server.identity.provider.service.ProviderKeys;
import de.splatgames.parison.server.identity.provider.service.ProviderType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/**
 * Checks the tokens a provider signs: the ID token of a sign-in and the logout token of a back-channel logout.
 *
 * <h2>ID tokens</h2>
 * Every ID token is checked against the provider's published keys (RS256, RS384, RS512, PS256, ES256 or ES384;
 * never an unsigned token) and by Spring Security's ID token rules: audience, authorized party, expiry and issue time
 * with a minute of skew, and for OpenID Connect providers an issuer equal to the configured one. For Entra ID the
 * issuer depends on the person's tenant: the token's {@code tid} must be one of the allowed tenants, and its
 * {@code iss} must be exactly the authority followed by that tenant and {@code /v2.0}. That closes the door Entra's
 * multi-tenant endpoints open, where any tenant in the world could otherwise sign in.
 *
 * <h2>Logout tokens</h2>
 * A back-channel logout token is checked against the same keys, and must name the provider as issuer (as above for
 * Entra ID), Parison's client id as audience, carry the back-channel logout event, a subject or session id, no nonce,
 * a token id ({@code jti}) not seen within the window, a type ({@code typ}) of {@code logout+jwt} if it names one,
 * and an issue time within {@link #LOGOUT_WINDOW} of now. A token is accepted once: its id is remembered until it
 * leaves the window, so a captured token cannot end sessions opened again later.
 *
 * <p>Decoders are built per use, so a provider's changed settings count at once; its keys are kept by
 * {@link ProviderKeys}. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProviderTokens implements JwtDecoderFactory<ClientRegistration> {

    /**
     * How far a logout token's issue time may lie from now.
     */
    public static final Duration LOGOUT_WINDOW = Duration.ofMinutes(10);

    /**
     * The event a back-channel logout token carries.
     */
    public static final String LOGOUT_EVENT = "http://schemas.openid.net/event/backchannel-logout";

    /**
     * The most logout token ids remembered.
     */
    public static final int MAX_SEEN = 10_000;

    /**
     * The signature algorithms accepted.
     */
    private static final List<SignatureAlgorithm> ALGORITHMS = List.of(SignatureAlgorithm.RS256,
            SignatureAlgorithm.RS384, SignatureAlgorithm.RS512, SignatureAlgorithm.PS256, SignatureAlgorithm.ES256,
            SignatureAlgorithm.ES384);

    /**
     * Stores the providers.
     */
    @NotNull
    private final SignInProviderRepository providers;

    /**
     * Keeps the providers' keys.
     */
    @NotNull
    private final ProviderKeys keys;

    /**
     * The ids of the logout tokens accepted within the window, with when each leaves it, oldest first.
     */
    @NotNull
    private final Map<String, Instant> seen = new LinkedHashMap<>();

    /**
     * The source of the current time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the component.
     *
     * @param providers stores the providers
     * @param keys      keeps the providers' keys
     * @param clock     the source of the current time
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderTokens(@NotNull final SignInProviderRepository providers,
                          @NotNull final ProviderKeys keys,
                          @NotNull final Clock clock) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the decoder of a provider's ID tokens.
     *
     * @param registration the provider's registration
     * @return the decoder
     * @throws IllegalStateException if the provider is gone or publishes no keys
     */
    @NotNull
    @Override
    public JwtDecoder createDecoder(@NotNull final ClientRegistration registration) {
        final SignInProviderEntity provider = this.providers.findByKey(registration.getRegistrationId())
                .orElseThrow(() -> new IllegalStateException("The provider is gone"));
        final NimbusJwtDecoder decoder = this.keys(provider);
        final OidcIdTokenValidator idToken = new OidcIdTokenValidator(registration);
        idToken.setClock(this.clock);
        final JwtTimestampValidator timestamps = new JwtTimestampValidator();
        timestamps.setClock(this.clock);
        final List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>(List.of(timestamps, idToken));
        if (ProviderType.ENTRA.name().equals(provider.type())) {
            validators.add(jwt -> tenantIssuer(provider, jwt, "invalid_id_token"));
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        decoder.setClaimSetConverter(OidcIdTokenDecoderFactory.createDefaultClaimTypeConverter());
        return decoder;
    }

    /**
     * Checks a back-channel logout token.
     *
     * @param provider the provider that sent it
     * @param token    the token
     * @return the checked token
     * @throws org.springframework.security.oauth2.jwt.JwtException if it does not check out
     */
    @NotNull
    public Jwt logoutToken(@NotNull final SignInProviderEntity provider, @NotNull final String token) {
        final NimbusJwtDecoder decoder = this.keys(provider);
        decoder.setJwtValidator(jwt -> this.logout(provider, jwt));
        return decoder.decode(token);
    }

    /**
     * Tells which issuer an Entra ID token of a tenant must name.
     *
     * @param authority the authority, such as {@code https://login.microsoftonline.com}
     * @param tenant    the tenant id
     * @return the issuer
     */
    @NotNull
    public static String entraIssuer(@NotNull final String authority, @NotNull final String tenant) {
        return authority + "/" + tenant + "/v2.0";
    }

    /**
     * Builds a decoder that checks signatures against a provider's published keys.
     *
     * @param provider the provider
     * @return the decoder, without claim checks yet
     * @throws IllegalStateException if the provider publishes no keys
     */
    @NotNull
    private NimbusJwtDecoder keys(@NotNull final SignInProviderEntity provider) {
        final String jwks = provider.jwkSetUri();
        if (jwks == null) {
            throw new IllegalStateException("The provider publishes no signing keys");
        }
        return NimbusJwtDecoder.withJwkSource(this.keys.of(provider.key(), jwks))
                .jwsAlgorithms(algorithms -> algorithms.addAll(ALGORITHMS)).build();
    }

    /**
     * Remembers a logout token's id, unless it was seen within the window.
     *
     * @param id    the provider key and the token id
     * @param until when the token leaves the window
     * @param now   the current time
     * @return {@code true} if it is its first use
     */
    private boolean firstUse(@NotNull final String id, @NotNull final Instant until, @NotNull final Instant now) {
        synchronized (this.seen) {
            this.seen.values().removeIf(end -> end.isBefore(now));
            if (this.seen.containsKey(id)) {
                return false;
            }
            this.seen.put(id, until);
            while (this.seen.size() > MAX_SEEN) {
                this.seen.remove(this.seen.keySet().iterator().next());
            }
            return true;
        }
    }

    /**
     * Checks the claims of a logout token.
     *
     * @param provider the provider
     * @param jwt      the token
     * @return the result
     */
    @NotNull
    private OAuth2TokenValidatorResult logout(@NotNull final SignInProviderEntity provider, @NotNull final Jwt jwt) {
        if (ProviderType.ENTRA.name().equals(provider.type())) {
            final OAuth2TokenValidatorResult tenant = tenantIssuer(provider, jwt, "invalid_logout_token");
            if (tenant.hasErrors()) {
                return tenant;
            }
        } else if (jwt.getIssuer() == null || !provider.issuer().equals(jwt.getIssuer().toString())) {
            return failure("invalid_logout_token", "The logout token names another issuer");
        }
        if (jwt.getAudience() == null || !jwt.getAudience().contains(provider.clientId())) {
            return failure("invalid_logout_token", "The logout token is meant for another client");
        }
        final Object events = jwt.getClaims().get("events");
        if (!(events instanceof final Map<?, ?> map) || !map.containsKey(LOGOUT_EVENT)) {
            return failure("invalid_logout_token", "The logout token carries no back-channel logout event");
        }
        if (jwt.getClaims().containsKey("nonce")) {
            return failure("invalid_logout_token", "A logout token must not carry a nonce");
        }
        final Object type = jwt.getHeaders().get("typ");
        if (type != null && !"logout+jwt".equalsIgnoreCase(type.toString())) {
            return failure("invalid_logout_token", "A logout token's type is logout+jwt");
        }
        if (jwt.getId() == null || jwt.getId().isBlank()) {
            return failure("invalid_logout_token", "The logout token carries no token id");
        }
        if (jwt.getSubject() == null && jwt.getClaimAsString("sid") == null) {
            return failure("invalid_logout_token", "The logout token names neither a subject nor a session");
        }
        final Instant issued = jwt.getIssuedAt();
        final Instant now = this.clock.instant();
        if (issued == null || issued.isBefore(now.minus(LOGOUT_WINDOW)) || issued.isAfter(now.plus(LOGOUT_WINDOW))) {
            return failure("invalid_logout_token", "The logout token is too old or from the future");
        }
        final Instant expires = jwt.getExpiresAt();
        if (expires != null && expires.isBefore(now.minus(Duration.ofMinutes(1)))) {
            return failure("invalid_logout_token", "The logout token has expired");
        }
        if (!this.firstUse(provider.key() + "\u0000" + jwt.getId(), issued.plus(LOGOUT_WINDOW), now)) {
            return failure("invalid_logout_token", "The logout token was used already");
        }
        return OAuth2TokenValidatorResult.success();
    }

    /**
     * Checks the tenant and issuer of an Entra ID token.
     *
     * @param provider the provider
     * @param jwt      the token
     * @param code     the error code to fail with
     * @return the result
     */
    @NotNull
    private static OAuth2TokenValidatorResult tenantIssuer(@NotNull final SignInProviderEntity provider,
                                                           @NotNull final Jwt jwt,
                                                           @NotNull final String code) {
        final String tenant = jwt.getClaimAsString("tid");
        if (tenant == null || !provider.allowedTenants().contains(tenant)) {
            return failure(code, "The token comes from a tenant that may not sign in");
        }
        final String issuer = jwt.getIssuer() == null ? null : jwt.getIssuer().toString();
        if (!entraIssuer(provider.issuer(), tenant).equals(issuer)) {
            return failure(code, "The token's issuer does not match its tenant");
        }
        return OAuth2TokenValidatorResult.success();
    }

    /**
     * Builds a failed result.
     *
     * @param code        the error code
     * @param description what is wrong
     * @return the result
     */
    @NotNull
    private static OAuth2TokenValidatorResult failure(@NotNull final String code, @Nullable final String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error(code, description, null));
    }
}
