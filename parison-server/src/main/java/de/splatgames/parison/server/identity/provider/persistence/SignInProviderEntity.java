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

package de.splatgames.parison.server.identity.provider.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A sign-in provider an administrator set up: the table {@code sign_in_provider}.
 *
 * <p>The key and the type never change. The client secret is stored sealed; this entity never sees it in clear text.
 * Lists (allowed tenants, allowed email domains) are stored one entry per line. The entity is changed only by the
 * provider administration, which checks every value first; the version guards against two administrators editing at
 * once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignInProviderRepository
 */
@Entity
@Table(name = "sign_in_provider")
public class SignInProviderEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The key, {@code [a-z0-9._-]} up to 64 characters; it names the provider in addresses and group mappings.
     */
    @Column(name = "provider_key", nullable = false, length = 64, updatable = false)
    @Nullable
    private String key;

    /**
     * The type's name: {@code OIDC}, {@code ENTRA} or {@code DISCORD}.
     */
    @Column(name = "type", nullable = false, length = 16, updatable = false)
    @Nullable
    private String type;

    /**
     * The text of the sign-in button.
     */
    @Column(name = "label", nullable = false, length = 60)
    @Nullable
    private String label;

    /**
     * The name of the button's icon.
     */
    @Column(name = "icon", nullable = false, length = 32)
    @Nullable
    private String icon;

    /**
     * Whether people may sign in with it.
     */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /**
     * The issuer: the configured one for OpenID Connect, the authority for Entra ID, the fixed one for Discord.
     */
    @Column(name = "issuer", nullable = false, length = 500)
    @Nullable
    private String issuer;

    /**
     * The client id Parison has at the provider.
     */
    @Column(name = "client_id", nullable = false, length = 255)
    @Nullable
    private String clientId;

    /**
     * The client secret, sealed; {@code null} for a public client.
     */
    @Column(name = "client_secret")
    @Nullable
    private String sealedSecret;

    /**
     * Where the browser is sent to sign in.
     */
    @Column(name = "authorization_uri", nullable = false, length = 1000)
    @Nullable
    private String authorizationUri;

    /**
     * Where the code is exchanged for tokens.
     */
    @Column(name = "token_uri", nullable = false, length = 1000)
    @Nullable
    private String tokenUri;

    /**
     * Where the provider's signing keys are published; {@code null} for a provider without ID tokens.
     */
    @Column(name = "jwk_set_uri", length = 1000)
    @Nullable
    private String jwkSetUri;

    /**
     * Where the person's details are read; {@code null} if the ID token carries them.
     */
    @Column(name = "user_info_uri", length = 1000)
    @Nullable
    private String userInfoUri;

    /**
     * Where the browser signs out of the provider; {@code null} if the provider offers none.
     */
    @Column(name = "end_session_uri", length = 1000)
    @Nullable
    private String endSessionUri;

    /**
     * Whether the provider names itself in every sign-in answer ({@code iss}), so an answer without it is refused.
     */
    @Column(name = "iss_parameter", nullable = false)
    private boolean issParameter;

    /**
     * The Entra ID tenant the sign-in goes to: a tenant id, a domain, {@code organizations} or {@code common}.
     */
    @Column(name = "tenant", length = 100)
    @Nullable
    private String tenant;

    /**
     * The Entra ID tenant ids whose people may sign in, one per line.
     */
    @Column(name = "allowed_tenants", length = 2000)
    @Nullable
    private String allowedTenants;

    /**
     * The Discord server whose members may sign in, or {@code null}.
     */
    @Column(name = "guild_id", length = 32)
    @Nullable
    private String guildId;

    /**
     * The Discord role a member needs, or {@code null}.
     */
    @Column(name = "required_role", length = 32)
    @Nullable
    private String requiredRole;

    /**
     * Whether people without an account get one at their first sign-in.
     */
    @Column(name = "allow_new_accounts", nullable = false)
    private boolean allowNewAccounts;

    /**
     * The email domains whose people may sign in, one per line; only verified addresses count.
     */
    @Column(name = "allowed_domains", length = 2000)
    @Nullable
    private String allowedDomains;

    /**
     * The group a person must be in to sign in, or {@code null}.
     */
    @Column(name = "required_group", length = 256)
    @Nullable
    private String requiredGroup;

    /**
     * The claim that carries the groups, or {@code null} for the type's default.
     */
    @Column(name = "groups_claim", length = 100)
    @Nullable
    private String groupsClaim;

    /**
     * Whether a person leaves the teams this provider put them in when they lose the group.
     */
    @Column(name = "remove_on_loss", nullable = false)
    private boolean removeOnLoss;

    /**
     * The group whose members administer the server, or {@code null} for none.
     */
    @Column(name = "administrator_group", length = 256)
    @Nullable
    private String administratorGroup;

    /**
     * Whether signing out of Parison also signs the browser out of the provider.
     */
    @Column(name = "provider_logout", nullable = false)
    private boolean providerLogout;

    /**
     * Whether the provider checks a second factor itself, so its ID token must say so and Parison asks for none.
     */
    @Column(name = "checks_second_factor", nullable = false)
    private boolean checksSecondFactor;

    /**
     * The {@code amr} or {@code acr} values that show the provider checked a second factor, one per line, or
     * {@code null} for the defaults.
     */
    @Column(name = "second_factor_values", length = 500)
    @Nullable
    private String secondFactorValues;

    /**
     * When it was set up.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    @Nullable
    private Instant createdAt;

    /**
     * When it was last changed.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * The version for optimistic locking.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected SignInProviderEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a provider, turned off, that admits only people who have an account.
     *
     * @param id    the row id
     * @param key   the key
     * @param type  the type's name
     * @param label the button text
     * @param icon  the button's icon
     * @param now   the current time
     * @throws NullPointerException if an argument is {@code null}
     */
    public SignInProviderEntity(@NotNull final UUID id,
                                @NotNull final String key,
                                @NotNull final String type,
                                @NotNull final String label,
                                @NotNull final String icon,
                                @NotNull final Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.key = Objects.requireNonNull(key, "key");
        this.type = Objects.requireNonNull(type, "type");
        this.label = Objects.requireNonNull(label, "label");
        this.icon = Objects.requireNonNull(icon, "icon");
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /**
     * Returns the row id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the key.
     *
     * @return the key
     */
    @NotNull
    public String key() {
        return Objects.requireNonNull(this.key, "key");
    }

    /**
     * Returns the type's name.
     *
     * @return {@code OIDC}, {@code ENTRA} or {@code DISCORD}
     */
    @NotNull
    public String type() {
        return Objects.requireNonNull(this.type, "type");
    }

    /**
     * Returns the button text.
     *
     * @return the label
     */
    @NotNull
    public String label() {
        return Objects.requireNonNull(this.label, "label");
    }

    /**
     * Returns the name of the button's icon.
     *
     * @return the icon
     */
    @NotNull
    public String icon() {
        return Objects.requireNonNull(this.icon, "icon");
    }

    /**
     * Tells whether people may sign in with it.
     *
     * @return {@code true} if it is turned on
     */
    public boolean enabled() {
        return this.enabled;
    }

    /**
     * Returns the issuer, or for Entra ID the authority.
     *
     * @return the issuer
     */
    @NotNull
    public String issuer() {
        return Objects.requireNonNull(this.issuer, "issuer");
    }

    /**
     * Returns the client id.
     *
     * @return the client id
     */
    @NotNull
    public String clientId() {
        return Objects.requireNonNull(this.clientId, "clientId");
    }

    /**
     * Returns the sealed client secret.
     *
     * @return the sealed secret, or {@code null} for a public client
     */
    @Nullable
    public String sealedSecret() {
        return this.sealedSecret;
    }

    /**
     * Returns where the browser is sent to sign in.
     *
     * @return the authorization endpoint
     */
    @NotNull
    public String authorizationUri() {
        return Objects.requireNonNull(this.authorizationUri, "authorizationUri");
    }

    /**
     * Returns where the code is exchanged for tokens.
     *
     * @return the token endpoint
     */
    @NotNull
    public String tokenUri() {
        return Objects.requireNonNull(this.tokenUri, "tokenUri");
    }

    /**
     * Returns where the signing keys are published.
     *
     * @return the key set address, or {@code null}
     */
    @Nullable
    public String jwkSetUri() {
        return this.jwkSetUri;
    }

    /**
     * Returns where the person's details are read.
     *
     * @return the user info endpoint, or {@code null}
     */
    @Nullable
    public String userInfoUri() {
        return this.userInfoUri;
    }

    /**
     * Returns where the browser signs out of the provider.
     *
     * @return the end-session endpoint, or {@code null}
     */
    @Nullable
    public String endSessionUri() {
        return this.endSessionUri;
    }

    /**
     * Tells whether every sign-in answer must name the provider.
     *
     * @return {@code true} if the provider sends {@code iss} with its answers
     */
    public boolean issParameter() {
        return this.issParameter;
    }

    /**
     * Returns the Entra ID tenant the sign-in goes to.
     *
     * @return the tenant, or {@code null} for other types
     */
    @Nullable
    public String tenant() {
        return this.tenant;
    }

    /**
     * Returns the Entra ID tenants whose people may sign in.
     *
     * @return the tenant ids; empty if none are listed
     */
    @NotNull
    @Unmodifiable
    public List<String> allowedTenants() {
        return lines(this.allowedTenants);
    }

    /**
     * Returns the Discord server whose members may sign in.
     *
     * @return the server id, or {@code null}
     */
    @Nullable
    public String guildId() {
        return this.guildId;
    }

    /**
     * Returns the Discord role a member needs.
     *
     * @return the role id, or {@code null}
     */
    @Nullable
    public String requiredRole() {
        return this.requiredRole;
    }

    /**
     * Tells whether people without an account get one at their first sign-in.
     *
     * @return {@code true} if new accounts are allowed
     */
    public boolean allowNewAccounts() {
        return this.allowNewAccounts;
    }

    /**
     * Returns the email domains whose people may sign in.
     *
     * @return the domains in lower case; empty if any domain may
     */
    @NotNull
    @Unmodifiable
    public List<String> allowedDomains() {
        return lines(this.allowedDomains);
    }

    /**
     * Returns the group a person must be in.
     *
     * @return the group, or {@code null}
     */
    @Nullable
    public String requiredGroup() {
        return this.requiredGroup;
    }

    /**
     * Returns the claim that carries the groups.
     *
     * @return the claim name, or {@code null} for the type's default
     */
    @Nullable
    public String groupsClaim() {
        return this.groupsClaim;
    }

    /**
     * Tells whether people leave this provider's teams when they lose the group.
     *
     * @return {@code true} if they do
     */
    public boolean removeOnLoss() {
        return this.removeOnLoss;
    }

    /**
     * Returns the group whose members administer the server.
     *
     * @return the group, or {@code null} for none
     */
    @Nullable
    public String administratorGroup() {
        return this.administratorGroup;
    }

    /**
     * Tells whether signing out also signs out of the provider.
     *
     * @return {@code true} if it does
     */
    public boolean providerLogout() {
        return this.providerLogout;
    }

    /**
     * Tells whether the provider checks a second factor itself.
     *
     * @return {@code true} if its ID token must show a second factor and Parison asks for none
     */
    public boolean checksSecondFactor() {
        return this.checksSecondFactor;
    }

    /**
     * Returns the {@code amr} or {@code acr} values the administrator named that show a second factor.
     *
     * @return the values, empty for the defaults
     */
    @NotNull
    @Unmodifiable
    public List<String> secondFactorValues() {
        return lines(this.secondFactorValues);
    }

    /**
     * Returns when it was set up.
     *
     * @return the time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns when it was last changed.
     *
     * @return the time
     */
    @NotNull
    public Instant updatedAt() {
        return Objects.requireNonNull(this.updatedAt, "updatedAt");
    }

    /**
     * Returns the version for optimistic locking.
     *
     * @return the version
     */
    public long version() {
        return this.version;
    }

    /**
     * Changes the button.
     *
     * @param newLabel the button text
     * @param newIcon  the icon's name
     * @param now      the current time
     */
    public void changeButton(@NotNull final String newLabel,
                             @NotNull final String newIcon,
                             @NotNull final Instant now) {
        this.label = Objects.requireNonNull(newLabel, "newLabel");
        this.icon = Objects.requireNonNull(newIcon, "newIcon");
        this.updatedAt = now;
    }

    /**
     * Turns sign-in with it on or off.
     *
     * @param newEnabled whether people may sign in with it
     * @param now        the current time
     */
    public void changeEnabled(final boolean newEnabled, @NotNull final Instant now) {
        this.enabled = newEnabled;
        this.updatedAt = now;
    }

    /**
     * Changes how Parison reaches the provider.
     *
     * @param connection the checked connection
     * @param now        the current time
     */
    public void changeConnection(@NotNull final Connection connection, @NotNull final Instant now) {
        this.issuer = connection.issuer();
        this.clientId = connection.clientId();
        this.sealedSecret = connection.sealedSecret();
        this.authorizationUri = connection.authorizationUri();
        this.tokenUri = connection.tokenUri();
        this.jwkSetUri = connection.jwkSetUri();
        this.userInfoUri = connection.userInfoUri();
        this.endSessionUri = connection.endSessionUri();
        this.issParameter = connection.issParameter();
        this.tenant = connection.tenant();
        this.allowedTenants = join(connection.allowedTenants());
        this.guildId = connection.guildId();
        this.updatedAt = now;
    }

    /**
     * Changes who may sign in with it.
     *
     * @param newAllowNewAccounts whether people without an account get one
     * @param newAllowedDomains   the allowed email domains, empty for any
     * @param newRequiredGroup    the required group, or {@code null}
     * @param newRequiredRole     the required Discord role, or {@code null}
     * @param now                 the current time
     */
    public void changeAccess(final boolean newAllowNewAccounts,
                             @NotNull final List<String> newAllowedDomains,
                             @Nullable final String newRequiredGroup,
                             @Nullable final String newRequiredRole,
                             @NotNull final Instant now) {
        this.allowNewAccounts = newAllowNewAccounts;
        this.allowedDomains = join(newAllowedDomains);
        this.requiredGroup = newRequiredGroup;
        this.requiredRole = newRequiredRole;
        this.updatedAt = now;
    }

    /**
     * Changes whether the provider checks a second factor itself.
     *
     * @param checks whether it does
     * @param values the {@code amr} or {@code acr} values that show it, empty for the defaults
     * @param now    the current time
     */
    public void changeSecondFactor(final boolean checks,
                                   @NotNull final List<String> values,
                                   @NotNull final Instant now) {
        this.checksSecondFactor = checks;
        this.secondFactorValues = join(values);
        this.updatedAt = now;
    }

    /**
     * Changes how the provider's groups are used.
     *
     * @param newGroupsClaim         the claim carrying the groups, or {@code null} for the default
     * @param newRemoveOnLoss        whether people leave this provider's teams when they lose the group
     * @param newAdministratorGroup  the group whose members administer the server, or {@code null}
     * @param newProviderLogout      whether signing out also signs out of the provider
     * @param now                    the current time
     */
    public void changeGroups(@Nullable final String newGroupsClaim,
                             final boolean newRemoveOnLoss,
                             @Nullable final String newAdministratorGroup,
                             final boolean newProviderLogout,
                             @NotNull final Instant now) {
        this.groupsClaim = newGroupsClaim;
        this.removeOnLoss = newRemoveOnLoss;
        this.administratorGroup = newAdministratorGroup;
        this.providerLogout = newProviderLogout;
        this.updatedAt = now;
    }

    /**
     * Splits stored lines.
     *
     * @param stored the stored text, or {@code null}
     * @return the lines without empty ones
     */
    @NotNull
    @Unmodifiable
    private static List<String> lines(@Nullable final String stored) {
        return stored == null ? List.of() : Arrays.stream(stored.split("\n")).filter(line -> !line.isEmpty())
                .toList();
    }

    /**
     * Joins values into stored lines.
     *
     * @param values the values
     * @return the text, or {@code null} for no values
     */
    @Nullable
    private static String join(@NotNull final List<String> values) {
        return values.isEmpty() ? null : String.join("\n", values);
    }

    /**
     * How Parison reaches a provider, checked and resolved.
     *
     * @param issuer           the issuer, or for Entra ID the authority
     * @param clientId         the client id
     * @param sealedSecret     the sealed client secret, or {@code null} for a public client
     * @param authorizationUri the authorization endpoint
     * @param tokenUri         the token endpoint
     * @param jwkSetUri        the key set address, or {@code null}
     * @param userInfoUri      the user info endpoint, or {@code null}
     * @param endSessionUri    the end-session endpoint, or {@code null}
     * @param issParameter     whether sign-in answers name the provider
     * @param tenant           the Entra ID tenant, or {@code null}
     * @param allowedTenants   the allowed Entra ID tenants
     * @param guildId          the Discord server, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Connection(@NotNull String issuer,
                             @NotNull String clientId,
                             @Nullable String sealedSecret,
                             @NotNull String authorizationUri,
                             @NotNull String tokenUri,
                             @Nullable String jwkSetUri,
                             @Nullable String userInfoUri,
                             @Nullable String endSessionUri,
                             boolean issParameter,
                             @Nullable String tenant,
                             @NotNull @Unmodifiable List<String> allowedTenants,
                             @Nullable String guildId) {

        /**
         * Checks the parts and copies the list.
         *
         * @throws NullPointerException if a required part is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Connection {
            Objects.requireNonNull(issuer, "issuer");
            Objects.requireNonNull(clientId, "clientId");
            Objects.requireNonNull(authorizationUri, "authorizationUri");
            Objects.requireNonNull(tokenUri, "tokenUri");
            allowedTenants = List.copyOf(allowedTenants);
        }

        /**
         * Returns a description without the sealed secret.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "Connection[" + this.issuer + ", " + this.clientId + "]";
        }
    }
}
