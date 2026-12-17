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

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The kinds of sign-in provider Parison knows.
 *
 * <p>The names are stored and sent by the API; they never change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ProviderType {

    /**
     * An OpenID Connect provider found through its discovery document, such as Keycloak, Authentik or Google. The
     * person is named by {@code sub}; an address counts only with {@code email_verified}; groups come from a claim,
     * {@code groups} unless another is set.
     */
    OIDC("key", "openid profile email"),

    /**
     * Microsoft Entra ID, for one tenant or for several ({@code organizations}, {@code common}). Its discovery
     * document names the issuer as a template, so the endpoints are built from the authority and each ID token's
     * issuer is checked against its own tenant ({@code tid}), which must be one of the allowed tenants. The person is
     * named by {@code oid}; Entra ID never says an address is verified, so no address is ever trusted. Groups come
     * from the {@code groups} and {@code roles} claims.
     */
    ENTRA("building", "openid profile email"),

    /**
     * Discord, through plain OAuth 2.0 and its {@code /users/@me} endpoint. The person is named by their Discord id;
     * the address counts only when Discord reports it {@code verified}. A Discord server (guild) can be required, and
     * the person's roles there serve as groups.
     */
    DISCORD("gamepad", "identify email");

    /**
     * The fixed issuer that names Discord accounts.
     */
    public static final String DISCORD_ISSUER = "https://discord.com";

    /**
     * The authority of Microsoft Entra ID.
     */
    public static final String ENTRA_AUTHORITY = "https://login.microsoftonline.com";

    /**
     * The scope that lets Parison read the person's membership in a Discord server.
     */
    public static final String DISCORD_GUILD_SCOPE = "guilds.members.read";

    /**
     * The icon a new provider of the type gets.
     */
    @NotNull
    private final String icon;

    /**
     * The scopes a sign-in asks for, separated by spaces.
     */
    @NotNull
    private final String scopes;

    /**
     * Creates a type.
     *
     * @param icon   the icon a new provider gets
     * @param scopes the scopes a sign-in asks for, separated by spaces
     */
    ProviderType(@NotNull final String icon, @NotNull final String scopes) {
        this.icon = icon;
        this.scopes = scopes;
    }

    /**
     * Returns the icon a new provider of the type gets.
     *
     * @return the icon's name
     */
    @NotNull
    public String icon() {
        return this.icon;
    }

    /**
     * Returns the scopes a sign-in asks for, before any the provider's options add.
     *
     * @return the scopes
     */
    @NotNull
    @Unmodifiable
    public List<String> scopes() {
        return List.of(this.scopes.split(" "));
    }

    /**
     * Tells whether the type signs in with OpenID Connect, so its sign-ins carry a signed ID token.
     *
     * @return {@code true} for {@link #OIDC} and {@link #ENTRA}
     */
    public boolean openIdConnect() {
        return this != DISCORD;
    }
}
