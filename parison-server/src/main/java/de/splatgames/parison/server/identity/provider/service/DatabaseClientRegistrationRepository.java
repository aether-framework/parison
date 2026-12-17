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

package de.splatgames.parison.server.identity.provider.service;

import de.splatgames.parison.server.common.security.SecretCipher;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderRepository;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderTokens;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The client registrations of the sign-in providers, read from the database at each lookup.
 *
 * <p>Spring Security's own repositories load their registrations once; this one builds a registration from the
 * provider's row every time it is asked, so a change an administrator saves counts at the next sign-in, and so does a
 * changed public address. Building is cheap: the endpoints were resolved when the provider was saved, so no lookup
 * makes a network request. The client secret is opened from its sealed form only here.
 *
 * <h2>What a registration holds</h2>
 * <ul>
 *   <li>The redirect address {@link #CALLBACK}: one per provider, so an answer can only be taken for the provider it
 *       was meant for. It starts with the server's public address, or with the address of the request when none is
 *       set.</li>
 *   <li>Proof Key for Code Exchange (PKCE) is always on; for OpenID Connect the sign-in also carries a nonce.</li>
 *   <li>For an OpenID Connect provider the configured issuer, which every ID token must name exactly. Entra ID has
 *       none here: its issuer differs per tenant, and {@link ProviderTokens} checks it.</li>
 *   <li>The scopes of the type, plus the Discord server scope when a server is required.</li>
 * </ul>
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DatabaseClientRegistrationRepository implements ClientRegistrationRepository {

    /**
     * The path of every provider's redirect address, with {@code {registrationId}} for the provider key.
     */
    public static final String CALLBACK = "/api/v1/sign-in/providers/{registrationId}/callback";

    /**
     * The purpose under which client secrets are sealed.
     */
    public static final String SECRET_PURPOSE = "sign-in-provider.client-secret";

    /**
     * Stores the providers.
     */
    @NotNull
    private final SignInProviderRepository providers;

    /**
     * Opens client secrets.
     */
    @NotNull
    private final SecretCipher cipher;

    /**
     * Knows the public address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Creates the repository.
     *
     * @param providers stores the providers
     * @param cipher    opens client secrets
     * @param settings  knows the public address
     * @throws NullPointerException if an argument is {@code null}
     */
    public DatabaseClientRegistrationRepository(@NotNull final SignInProviderRepository providers,
                                                @NotNull final SecretCipher cipher,
                                                @NotNull final ServerSettings settings) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns the registration of a provider, turned on or not.
     *
     * @param registrationId the provider key
     * @return the registration, or {@code null} if there is no provider with the key
     */
    @Nullable
    @Override
    @Transactional(readOnly = true)
    public ClientRegistration findByRegistrationId(@NotNull final String registrationId) {
        return this.providers.findByKey(registrationId).map(this::registration).orElse(null);
    }

    /**
     * Returns the redirect address of a provider, as an administrator pastes it into the provider.
     *
     * @param key the provider key
     * @return the address, or empty if the server's public address is not set
     */
    @NotNull
    public Optional<String> redirectUri(@NotNull final String key) {
        return this.settings.publicUrl().map(url -> url + CALLBACK.replace("{registrationId}", key));
    }

    /**
     * Builds the registration of a provider.
     *
     * @param provider the provider
     * @return the registration
     */
    @NotNull
    public ClientRegistration registration(@NotNull final SignInProviderEntity provider) {
        final ProviderType type = ProviderType.valueOf(provider.type());
        final String secret = provider.sealedSecret() == null ? null
                : this.cipher.open(SECRET_PURPOSE, provider.sealedSecret());
        final List<String> scopes = new ArrayList<>(type.scopes());
        if (type == ProviderType.DISCORD && provider.guildId() != null) {
            scopes.add(ProviderType.DISCORD_GUILD_SCOPE);
        }
        final String base = this.settings.publicUrl().map(Object::toString).orElse("{baseUrl}");
        final ClientRegistration.Builder builder = ClientRegistration.withRegistrationId(provider.key())
                .clientName(provider.label())
                .clientId(provider.clientId())
                .clientAuthenticationMethod(secret == null ? ClientAuthenticationMethod.NONE
                        : ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(base + CALLBACK)
                .scope(scopes)
                .authorizationUri(provider.authorizationUri())
                .tokenUri(provider.tokenUri())
                .jwkSetUri(provider.jwkSetUri())
                .userInfoUri(provider.userInfoUri())
                .userNameAttributeName(type == ProviderType.DISCORD ? "id" : "sub")
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build());
        if (secret != null) {
            builder.clientSecret(secret);
        }
        if (type == ProviderType.OIDC) {
            builder.issuerUri(provider.issuer());
        }
        return builder.build();
    }
}
