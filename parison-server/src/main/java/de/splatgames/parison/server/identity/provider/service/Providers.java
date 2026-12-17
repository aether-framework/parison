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

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.security.SecretCipher;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityRepository;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethodSource;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethods;
import de.splatgames.parison.server.identity.provider.dto.ProviderViews;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderRepository;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderAccounts;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderMethods;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderSignIn;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.organization.persistence.TeamGroupRepository;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Sets up, changes and removes sign-in providers; server administrators only.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A new provider starts turned off and admits only people who have an account. Its key and type never
 *       change.</li>
 *   <li>An OpenID Connect provider's discovery document is read when it is saved: its {@code issuer} must equal the
 *       issuer typed exactly, and the endpoints it names are stored, so a typo fails here and not at sign-in. Every
 *       address is {@code https}, or {@code http} to this machine only. Entra ID and Discord need no discovery: their
 *       endpoints follow from the authority (and tenant) or the base address.</li>
 *   <li>Entra ID lists the tenant ids whose people may sign in; a tenant given as an id lists itself. Entra ID never
 *       verifies addresses, so it cannot limit by email domain.</li>
 *   <li>New accounts need a condition: an email domain, a group, a Discord server, or Entra ID's tenants. Signing
 *       out of the provider too needs the provider's end-session endpoint.</li>
 *   <li>The client secret is sealed before it is stored and never returned.</li>
 *   <li>A provider some account signs in with alone cannot be removed; turning it off is the way to stop it. Removing
 *       a provider disconnects its accounts and removes its group mappings.</li>
 *   <li>Every change writes {@link SecurityEventKind#PROVIDER_CHANGED}, without secret values.</li>
 * </ul>
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class Providers {

    /**
     * What a provider key looks like.
     */
    private static final Pattern KEY = Pattern.compile("[a-z0-9._-]{1,64}");

    /**
     * What an icon name looks like.
     */
    private static final Pattern ICON = Pattern.compile("[a-z0-9-]{1,32}");

    /**
     * What an Entra ID tenant id looks like.
     */
    private static final Pattern GUID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"
            + "-[0-9a-fA-F]{12}");

    /**
     * What an Entra ID tenant looks like: an id, a domain, {@code organizations} or {@code common}.
     */
    private static final Pattern TENANT = Pattern.compile("[A-Za-z0-9.-]{1,100}");

    /**
     * What a Discord id looks like.
     */
    private static final Pattern SNOWFLAKE = Pattern.compile("[0-9]{1,32}");

    /**
     * What an email domain looks like.
     */
    private static final Pattern DOMAIN = Pattern.compile("[a-z0-9-]+(\\.[a-z0-9-]+)+");

    /**
     * What a claim name looks like.
     */
    private static final Pattern CLAIM = Pattern.compile("[A-Za-z0-9_:./-]{1,100}");

    /**
     * The longest group name.
     */
    private static final int MAX_GROUP = 256;

    /**
     * The longest button text.
     */
    private static final int MAX_LABEL = 60;

    /**
     * Stores the providers.
     */
    @NotNull
    private final SignInProviderRepository providers;

    /**
     * Stores the connected provider accounts.
     */
    @NotNull
    private final UserIdentityRepository identities;

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Stores the group mappings.
     */
    @NotNull
    private final TeamGroupRepository groups;

    /**
     * Names every way an account signs in.
     */
    @NotNull
    private final SignInMethods methods;

    /**
     * Builds registrations and redirect addresses.
     */
    @NotNull
    private final DatabaseClientRegistrationRepository registrations;

    /**
     * Reads discovery documents.
     */
    @NotNull
    private final ProviderHttp http;

    /**
     * Seals client secrets.
     */
    @NotNull
    private final SecretCipher cipher;

    /**
     * Knows the public address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of timestamps and ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param providers     stores the providers
     * @param identities    stores the connected provider accounts
     * @param users         stores accounts
     * @param groups        stores the group mappings
     * @param methods       names every way an account signs in
     * @param registrations builds registrations and redirect addresses
     * @param http          reads discovery documents
     * @param cipher        seals client secrets
     * @param settings      knows the public address
     * @param events        writes the security log
     * @param clock         the source of timestamps and ids
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public Providers(@NotNull final SignInProviderRepository providers,
                     @NotNull final UserIdentityRepository identities,
                     @NotNull final UserRepository users,
                     @NotNull final TeamGroupRepository groups,
                     @NotNull final SignInMethods methods,
                     @NotNull final DatabaseClientRegistrationRepository registrations,
                     @NotNull final ProviderHttp http,
                     @NotNull final SecretCipher cipher,
                     @NotNull final ServerSettings settings,
                     @NotNull final SecurityEvents events,
                     @NotNull final Clock clock) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.identities = Objects.requireNonNull(identities, "identities");
        this.users = Objects.requireNonNull(users, "users");
        this.groups = Objects.requireNonNull(groups, "groups");
        this.methods = Objects.requireNonNull(methods, "methods");
        this.registrations = Objects.requireNonNull(registrations, "registrations");
        this.http = Objects.requireNonNull(http, "http");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns every provider.
     *
     * @param actor the administrator
     * @return the providers ordered by label
     * @throws ApiException with status 403 if {@code actor} is no active administrator
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ProviderViews.Provider> list(@NotNull final UserEntity actor) {
        requireAdministrator(actor);
        return this.providers.findAllByOrderByLabelAscKeyAsc().stream().map(this::view).toList();
    }

    /**
     * Returns one provider.
     *
     * @param actor the administrator
     * @param key   the provider key
     * @return the provider
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no such
     *                      provider
     */
    @NotNull
    @Transactional(readOnly = true)
    public ProviderViews.Provider get(@NotNull final UserEntity actor, @NotNull final String key) {
        requireAdministrator(actor);
        return this.view(this.find(key));
    }

    /**
     * Returns a provider for the sign-in code, which checks the administrator itself.
     *
     * @param key the provider key
     * @return the provider
     * @throws ApiException with status 404 if there is no such provider
     */
    @NotNull
    @Transactional(readOnly = true)
    public SignInProviderEntity find(@NotNull final String key) {
        return this.providers.findByKey(key)
                .orElseThrow(() -> ApiException.notFound("There is no sign-in provider " + key));
    }

    /**
     * Returns the addresses to paste into a provider that is about to be set up.
     *
     * @param actor the administrator
     * @param key   the key the provider will have
     * @param type  its type's name
     * @return the addresses; empty addresses while the server's public address is not set
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 422 if the key or the type is
     *                      invalid
     */
    @NotNull
    public ProviderViews.Addresses addresses(@NotNull final UserEntity actor,
                                             @Nullable final String key,
                                             @Nullable final String type) {
        requireAdministrator(actor);
        return this.addresses(requireKey(key), type(type));
    }

    /**
     * Sets up a provider.
     *
     * @param actor   the administrator
     * @param request what to set up
     * @return the provider, turned off
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 409 if the key is taken, 422
     *                      if a value breaks a rule or the provider's discovery document cannot be read
     */
    @NotNull
    @Transactional
    public ProviderViews.Provider create(@NotNull final UserEntity actor,
                                         @NotNull final ProviderViews.CreateProvider request) {
        requireAdministrator(actor);
        final ProviderType type = type(request.type());
        final String key = requireKey(request.key());
        if (this.providers.findByKey(key).isPresent()) {
            throw ApiException.conflict("There is a sign-in provider " + key + " already; choose another key");
        }
        final String label = label(request.label() == null || request.label().isBlank() ? defaultLabel(type)
                : request.label());
        final String icon = icon(request.icon() == null || request.icon().isBlank() ? type.icon() : request.icon());
        final Instant now = this.clock.instant();
        final SignInProviderEntity provider = new SignInProviderEntity(UUID.fromString(OrderedIds.next(this.clock)),
                key, type.name(), label, icon, now);
        final String secret = blankToNull(request.clientSecret());
        provider.changeConnection(this.connection(type, request.issuer(), request.clientId(),
                secret == null ? null : this.seal(secret), request.tenant(), request.allowedTenants(),
                request.guildId()), now);
        final SignInProviderEntity saved = this.providers.saveAndFlush(provider);
        this.events.event(SecurityEventKind.PROVIDER_CHANGED).actor(actor).detail("provider", key)
                .detail("change", "created").detail("type", type.name()).record();
        return this.view(saved);
    }

    /**
     * Changes a provider.
     *
     * @param actor   the administrator
     * @param key     the provider key
     * @param request the change; absent values stay as they are
     * @return the provider after the change
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no such
     *                      provider, 409 if the version is not the current one, 422 if a value breaks a rule
     */
    @NotNull
    @Transactional
    public ProviderViews.Provider change(@NotNull final UserEntity actor,
                                         @NotNull final String key,
                                         @NotNull final ProviderViews.ChangeProvider request) {
        requireAdministrator(actor);
        final SignInProviderEntity provider = this.find(key);
        final long version = Names.requireVersion(request.version());
        if (version != provider.version()) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "Someone changed " + provider.label()
                    + " meanwhile; reload it and make the change again");
        }
        final ProviderType type = ProviderType.valueOf(provider.type());
        final Instant now = this.clock.instant();
        final List<String> changed = new ArrayList<>();
        if (request.label() != null || request.icon() != null) {
            provider.changeButton(request.label() == null ? provider.label() : label(request.label()),
                    request.icon() == null ? provider.icon() : icon(request.icon()), now);
            changed.add("button");
        }
        if (request.issuer() != null || request.clientId() != null || request.clientSecret() != null
                || request.tenant() != null || request.allowedTenants() != null || request.guildId() != null) {
            final String sealed;
            if (request.clientSecret() == null) {
                sealed = provider.sealedSecret();
            } else if (request.clientSecret().isEmpty()) {
                sealed = null;
            } else {
                sealed = this.seal(request.clientSecret());
            }
            provider.changeConnection(this.connection(type, request.issuer() != null ? request.issuer()
                    : provider.issuer(),
                    request.clientId() != null ? request.clientId() : provider.clientId(), sealed,
                    request.tenant() != null ? request.tenant() : provider.tenant(),
                    request.allowedTenants() != null ? request.allowedTenants() : provider.allowedTenants(),
                    request.guildId() != null ? request.guildId() : provider.guildId()), now);
            changed.add("connection");
            if (request.clientSecret() != null) {
                changed.add("secret");
            }
        }
        if (request.allowNewAccounts() != null || request.allowedDomains() != null || request.requiredGroup() != null
                || request.requiredRole() != null) {
            final List<String> domains = request.allowedDomains() == null ? provider.allowedDomains()
                    : domains(request.allowedDomains());
            if (type == ProviderType.ENTRA && !domains.isEmpty()) {
                throw ApiException.invalid("Entra ID never says an address is verified, so it cannot be limited by "
                        + "email domain; limit it by tenant or group instead");
            }
            final String role = request.requiredRole() == null ? provider.requiredRole()
                    : snowflake("role", blankToNull(request.requiredRole()));
            provider.changeAccess(request.allowNewAccounts() == null ? provider.allowNewAccounts()
                    : request.allowNewAccounts(), domains, request.requiredGroup() == null ? provider.requiredGroup()
                    : group("required group", blankToNull(request.requiredGroup())), role, now);
            changed.add("access");
        }
        if (request.groupsClaim() != null || request.removeOnLoss() != null || request.administratorGroup() != null
                || request.providerLogout() != null) {
            final String claim = request.groupsClaim() == null ? provider.groupsClaim()
                    : blankToNull(request.groupsClaim());
            if (claim != null && !CLAIM.matcher(claim).matches()) {
                throw ApiException.invalid("A claim name has 1 to 100 letters, digits and the characters _ : . / -");
            }
            final String administrators = request.administratorGroup() == null ? provider.administratorGroup()
                    : group("administrator group", blankToNull(request.administratorGroup()));
            provider.changeGroups(claim, request.removeOnLoss() == null ? provider.removeOnLoss()
                    : request.removeOnLoss(), administrators, request.providerLogout() == null
                    ? provider.providerLogout() : request.providerLogout(), now);
            changed.add(request.administratorGroup() != null ? "groups,administrators" : "groups");
        }
        if (request.checksSecondFactor() != null || request.secondFactorValues() != null) {
            final boolean checks = request.checksSecondFactor() == null ? provider.checksSecondFactor()
                    : request.checksSecondFactor();
            if (checks && type == ProviderType.DISCORD) {
                throw ApiException.invalid("Discord never tells whether it checked a second factor; Parison asks "
                        + "for the person's own second factor after a Discord sign-in instead");
            }
            provider.changeSecondFactor(checks, request.secondFactorValues() == null
                    ? provider.secondFactorValues() : secondFactorValues(request.secondFactorValues()), now);
            changed.add("second-factor");
        }
        if (request.enabled() != null && request.enabled() != provider.enabled()) {
            provider.changeEnabled(request.enabled(), now);
            changed.add(request.enabled() ? "enabled" : "disabled");
        }
        this.requireConsistent(provider, type);
        final SignInProviderEntity saved = this.providers.saveAndFlush(provider);
        if (!changed.isEmpty()) {
            this.events.event(SecurityEventKind.PROVIDER_CHANGED).actor(actor).detail("provider", key)
                    .detail("change", String.join(",", changed)).record();
        }
        return this.view(saved);
    }

    /**
     * Removes a provider, disconnecting its accounts and removing its group mappings.
     *
     * @param actor the administrator
     * @param key   the provider key
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no such
     *                      provider, 409 if an account signs in with it alone
     */
    @Transactional
    public void delete(@NotNull final UserEntity actor, @NotNull final String key) {
        requireAdministrator(actor);
        final SignInProviderEntity provider = this.find(key);
        final List<String> stranded = new ArrayList<>();
        for (final UserIdentityEntity identity : this.identities.findByProviderId(provider.id())) {
            this.users.findById(identity.userId()).ifPresent(user -> {
                final boolean other = this.methods.of(user).stream().anyMatch(method -> !isProvider(method, key));
                if (!other && user.active()) {
                    stranded.add(user.displayName());
                }
            });
        }
        if (!stranded.isEmpty()) {
            throw ApiException.conflict(String.join(", ", stranded) + (stranded.size() == 1 ? " signs" : " sign")
                    + " in only with " + provider.label() + "; turn it off instead, or give them another way to sign "
                    + "in first");
        }
        final long connected = this.identities.countByProviderId(provider.id());
        this.groups.deleteAll(this.groups.findByProvider(key));
        this.providers.delete(provider);
        this.providers.flush();
        this.events.event(SecurityEventKind.PROVIDER_CHANGED).actor(actor).detail("provider", key)
                .detail("change", "deleted").detail("disconnected", connected).record();
    }

    /**
     * Describes a provider for its administrator.
     *
     * @param provider the provider
     * @return the description
     */
    @NotNull
    ProviderViews.Provider view(@NotNull final SignInProviderEntity provider) {
        final ProviderType type = ProviderType.valueOf(provider.type());
        return new ProviderViews.Provider(provider.key(), provider.type(), provider.label(), provider.icon(),
                provider.enabled(), provider.issuer(), provider.clientId(), provider.sealedSecret() != null,
                provider.tenant(), provider.allowedTenants(), provider.guildId(), provider.requiredRole(),
                provider.allowNewAccounts(), provider.allowedDomains(), provider.requiredGroup(),
                provider.groupsClaim(), provider.removeOnLoss(), provider.administratorGroup(),
                provider.providerLogout(), provider.endSessionUri() != null, provider.checksSecondFactor(),
                provider.secondFactorValues(), this.addresses(provider.key(), type),
                this.identities.countByProviderId(provider.id()), provider.version(), provider.updatedAt());
    }

    /**
     * Returns the addresses to paste into a provider.
     *
     * @param key  the provider key
     * @param type the type
     * @return the addresses
     */
    @NotNull
    private ProviderViews.Addresses addresses(@NotNull final String key, @NotNull final ProviderType type) {
        final Optional<String> base = this.settings.publicUrl().map(Object::toString);
        return new ProviderViews.Addresses(this.registrations.redirectUri(key).orElse(null),
                type == ProviderType.DISCORD ? null : base.map(url -> url + ProviderSignIn.BASE + "/" + key
                        + "/back-channel-logout").orElse(null), base.map(url -> url + "/login").orElse(null));
    }

    /**
     * Checks and resolves how Parison reaches a provider.
     *
     * @param type           the type
     * @param issuer         the issuer, authority or base address, or {@code null}
     * @param clientId       the client id
     * @param sealedSecret   the sealed secret, or {@code null}
     * @param tenant         the Entra ID tenant, or {@code null}
     * @param allowedTenants the allowed tenants, or {@code null}
     * @param guildId        the Discord server, or {@code null}
     * @return the connection
     * @throws ApiException with status 422 if a value breaks a rule or the discovery document cannot be read
     */
    @NotNull
    private SignInProviderEntity.Connection connection(@NotNull final ProviderType type,
                                                       @Nullable final String issuer,
                                                       @Nullable final String clientId,
                                                       @Nullable final String sealedSecret,
                                                       @Nullable final String tenant,
                                                       @Nullable final List<String> allowedTenants,
                                                       @Nullable final String guildId) {
        final String client = clientId == null ? "" : clientId.strip();
        if (client.isEmpty() || client.length() > 255) {
            throw ApiException.invalid("The client id is missing or longer than 255 characters");
        }
        if (sealedSecret == null && type != ProviderType.OIDC) {
            throw ApiException.invalid("The client secret is missing");
        }
        return switch (type) {
            case OIDC -> this.discover(address("issuer", issuer, null), client, sealedSecret);
            case ENTRA -> {
                final String authority = address("authority", issuer, ProviderType.ENTRA_AUTHORITY);
                final String checkedTenant = tenant == null ? "" : tenant.strip();
                if (!TENANT.matcher(checkedTenant).matches()) {
                    throw ApiException.invalid("The tenant is a tenant id, a tenant domain, 'organizations' or "
                            + "'common'");
                }
                final LinkedHashSet<String> tenants = new LinkedHashSet<>();
                for (final String allowed : Objects.requireNonNullElse(allowedTenants, List.<String>of())) {
                    final String value = allowed.strip().toLowerCase(Locale.ROOT);
                    if (value.isEmpty()) {
                        continue;
                    }
                    if (!GUID.matcher(value).matches()) {
                        throw ApiException.invalid(allowed + " is no tenant id; tenant ids look like "
                                + "72f988bf-86f1-41af-91ab-2d7cd011db47");
                    }
                    tenants.add(value);
                }
                if (tenants.isEmpty() && GUID.matcher(checkedTenant).matches()) {
                    tenants.add(checkedTenant.toLowerCase(Locale.ROOT));
                }
                if (tenants.isEmpty()) {
                    throw ApiException.invalid("List the tenant ids whose people may sign in; with '"
                            + checkedTenant + "' every Entra ID tenant in the world could sign in otherwise");
                }
                final String base = authority + "/" + checkedTenant;
                yield new SignInProviderEntity.Connection(authority, client, sealedSecret,
                        base + "/oauth2/v2.0/authorize", base + "/oauth2/v2.0/token", base + "/discovery/v2.0/keys",
                        null, base + "/oauth2/v2.0/logout", false, checkedTenant, List.copyOf(tenants), null);
            }
            case DISCORD -> {
                final String base = address("base address", issuer, ProviderType.DISCORD_ISSUER);
                yield new SignInProviderEntity.Connection(base, client, sealedSecret, base + "/oauth2/authorize",
                        base + "/api/oauth2/token", null, base + "/api/users/@me", null, false, null, List.of(),
                        snowflake("server", blankToNull(guildId)));
            }
        };
    }

    /**
     * Reads an OpenID Connect provider's discovery document.
     *
     * @param issuer       the issuer
     * @param clientId     the client id
     * @param sealedSecret the sealed secret, or {@code null}
     * @return the connection with the endpoints the document names
     * @throws ApiException with status 422 if the document cannot be read or does not fit
     */
    @NotNull
    private SignInProviderEntity.Connection discover(@NotNull final String issuer,
                                                     @NotNull final String clientId,
                                                     @Nullable final String sealedSecret) {
        final URI document = URI.create((issuer.endsWith("/") ? issuer.substring(0, issuer.length() - 1) : issuer)
                + "/.well-known/openid-configuration");
        // One answer for every way the document cannot be read, so the form tells nothing about what answers at an
        // address beyond whether it is a discovery document.
        final String unreadable = "Parison could not read an OpenID Connect discovery document at " + document
                + "; check the issuer";
        final JsonNode metadata;
        try {
            metadata = this.http.json(document, null).orElseThrow(() -> ApiException.invalid(unreadable));
        } catch (final ProviderHttp.ProviderHttpException exception) {
            if (exception.getMessage() != null && exception.getMessage().startsWith("may not ask")) {
                throw ApiException.invalid("Parison " + exception.getMessage());
            }
            throw ApiException.invalid(unreadable);
        }
        if (!metadata.path("authorization_endpoint").isString() || !metadata.path("jwks_uri").isString()) {
            throw ApiException.invalid(unreadable);
        }
        final String named = metadata.path("issuer").asString("");
        if (!issuer.equals(named)) {
            throw ApiException.invalid("The provider names itself " + (named.isEmpty() ? "nothing" : named)
                    + ", not " + issuer + "; use exactly the issuer it names");
        }
        return new SignInProviderEntity.Connection(issuer, clientId, sealedSecret,
                endpoint(metadata, "authorization_endpoint", true), endpoint(metadata, "token_endpoint", true),
                endpoint(metadata, "jwks_uri", true), endpoint(metadata, "userinfo_endpoint", false),
                endpoint(metadata, "end_session_endpoint", false),
                metadata.path("authorization_response_iss_parameter_supported").asBoolean(false), null, List.of(),
                null);
    }

    /**
     * Reads an endpoint from a discovery document.
     *
     * @param metadata the document
     * @param name     the field
     * @param required whether it must be there
     * @return the endpoint, or {@code null} if it is optional and missing
     * @throws ApiException with status 422 if it is required and missing, or not an allowed address
     */
    @Nullable
    private static String endpoint(@NotNull final JsonNode metadata,
                                   @NotNull final String name,
                                   final boolean required) {
        final String value = metadata.path(name).asString("");
        if (value.isEmpty()) {
            if (required) {
                throw ApiException.invalid("The provider's discovery document names no " + name);
            }
            return null;
        }
        if (!ProviderHttp.allowed(parse(value))) {
            throw ApiException.invalid("The provider's " + name + " " + value + " is not https");
        }
        return value;
    }

    /**
     * Checks that a provider's settings fit together.
     *
     * @param provider the provider
     * @param type     its type
     * @throws ApiException with status 422 if they do not
     */
    private void requireConsistent(@NotNull final SignInProviderEntity provider, @NotNull final ProviderType type) {
        if (provider.allowNewAccounts() && !ProviderAccounts.guarded(type, provider.allowedDomains(),
                provider.requiredGroup(), provider.guildId())) {
            throw ApiException.invalid("Before people can create their own account, name who may: an email domain"
                    + (type == ProviderType.DISCORD ? " or a Discord server" : " or a group"));
        }
        if (provider.requiredRole() != null && provider.guildId() == null) {
            throw ApiException.invalid("A required role needs the Discord server it belongs to");
        }
        if (provider.providerLogout() && provider.endSessionUri() == null) {
            throw ApiException.invalid(provider.label() + " offers no way to sign out from Parison");
        }
    }

    /**
     * Seals a client secret.
     *
     * @param secret the secret
     * @return the sealed secret
     * @throws ApiException with status 422 if it is longer than 2,000 characters
     */
    @NotNull
    private String seal(@NotNull final String secret) {
        if (secret.length() > 2_000) {
            throw ApiException.invalid("The client secret is longer than 2000 characters");
        }
        return this.cipher.seal(DatabaseClientRegistrationRepository.SECRET_PURPOSE, secret);
    }

    /**
     * Checks an address an administrator typed.
     *
     * @param what     what it is, for the refusal
     * @param value    the address, or {@code null}
     * @param fallback the address to use when none is given, or {@code null} if one is required
     * @return the address without a trailing slash (except for an issuer, which is kept as typed)
     * @throws ApiException with status 422 if it is missing or not allowed
     */
    @NotNull
    private static String address(@NotNull final String what,
                                  @Nullable final String value,
                                  @Nullable final String fallback) {
        final String typed = value == null ? "" : value.strip();
        if (typed.isEmpty()) {
            if (fallback == null) {
                throw ApiException.invalid("The " + what + " is missing");
            }
            return fallback;
        }
        if (typed.length() > 500 || !ProviderHttp.allowed(parse(typed)) || parse(typed).getQuery() != null) {
            throw ApiException.invalid("The " + what + " must be an https address without a query (http only to "
                    + "this machine)");
        }
        return fallback == null ? typed : typed.replaceAll("/+$", "");
    }

    /**
     * Parses an address.
     *
     * @param value the text
     * @return the address
     * @throws ApiException with status 422 if it is none
     */
    @NotNull
    private static URI parse(@NotNull final String value) {
        try {
            return new URI(value);
        } catch (final java.net.URISyntaxException exception) {
            throw ApiException.invalid(value + " is no address");
        }
    }

    /**
     * Checks a key.
     *
     * @param key the key, or {@code null}
     * @return the key
     * @throws ApiException with status 422 if it breaks the rule
     */
    @NotNull
    private static String requireKey(@Nullable final String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw ApiException.invalid("A key has 1 to 64 lower-case letters, digits and the characters . _ -");
        }
        return key;
    }

    /**
     * Parses a type.
     *
     * @param type the type's name, or {@code null}
     * @return the type
     * @throws ApiException with status 422 if it is none
     */
    @NotNull
    private static ProviderType type(@Nullable final String type) {
        try {
            return ProviderType.valueOf(Objects.requireNonNull(type));
        } catch (final IllegalArgumentException | NullPointerException exception) {
            throw ApiException.invalid("The type is OIDC, ENTRA or DISCORD");
        }
    }

    /**
     * Checks a button text.
     *
     * @param label the text
     * @return the stripped text
     * @throws ApiException with status 422 if it is empty or too long
     */
    @NotNull
    private static String label(@NotNull final String label) {
        final String stripped = label.strip();
        if (stripped.isEmpty() || stripped.length() > MAX_LABEL) {
            throw ApiException.invalid("The button text has 1 to " + MAX_LABEL + " characters");
        }
        return stripped;
    }

    /**
     * Checks an icon name.
     *
     * @param icon the name
     * @return the name
     * @throws ApiException with status 422 if it breaks the rule
     */
    @NotNull
    private static String icon(@NotNull final String icon) {
        if (!ICON.matcher(icon).matches()) {
            throw ApiException.invalid("An icon name has 1 to 32 lower-case letters, digits and '-'");
        }
        return icon;
    }

    /**
     * Checks a group name.
     *
     * @param what  what it is, for the refusal
     * @param group the name, or {@code null}
     * @return the name, or {@code null}
     * @throws ApiException with status 422 if it is too long
     */
    @Nullable
    private static String group(@NotNull final String what, @Nullable final String group) {
        if (group != null && group.length() > MAX_GROUP) {
            throw ApiException.invalid("The " + what + " is longer than " + MAX_GROUP + " characters");
        }
        return group;
    }

    /**
     * Checks a Discord id.
     *
     * @param what  what it is, for the refusal
     * @param value the id, or {@code null}
     * @return the id, or {@code null}
     * @throws ApiException with status 422 if it is no Discord id
     */
    @Nullable
    private static String snowflake(@NotNull final String what, @Nullable final String value) {
        if (value != null && !SNOWFLAKE.matcher(value).matches()) {
            throw ApiException.invalid("The Discord " + what + " is given by its id, a number");
        }
        return value;
    }

    /**
     * Checks email domains.
     *
     * @param domains the domains
     * @return the domains in lower case, without duplicates
     * @throws ApiException with status 422 if one is no domain
     */
    @NotNull
    @Unmodifiable
    private static List<String> domains(@NotNull final List<String> domains) {
        final LinkedHashSet<String> checked = new LinkedHashSet<>();
        for (final String domain : domains) {
            final String value = domain.strip().toLowerCase(Locale.ROOT).replaceFirst("^@", "");
            if (value.isEmpty()) {
                continue;
            }
            if (value.length() > 253 || !DOMAIN.matcher(value).matches()) {
                throw ApiException.invalid(domain + " is no email domain");
            }
            checked.add(value);
        }
        return List.copyOf(checked);
    }

    /**
     * Checks the {@code amr} or {@code acr} values that show a second factor.
     *
     * @param values the values as typed
     * @return the values, stripped, without blanks and repeats
     * @throws ApiException with status 422 if a value breaks a rule or there are more than 20
     */
    @NotNull
    @Unmodifiable
    private static List<String> secondFactorValues(@NotNull final List<String> values) {
        final LinkedHashSet<String> checked = new LinkedHashSet<>();
        for (final String value : values) {
            final String stripped = value == null ? "" : value.strip();
            if (stripped.isEmpty()) {
                continue;
            }
            if (!CLAIM.matcher(stripped).matches()) {
                throw ApiException.invalid(stripped + " is no amr or acr value; they have 1 to 100 letters, digits "
                        + "and the characters _ : . / -");
            }
            checked.add(stripped);
        }
        if (checked.size() > 20) {
            throw ApiException.invalid("Name at most 20 values that show a second factor");
        }
        return List.copyOf(checked);
    }

    /**
     * Turns an empty text into {@code null}.
     *
     * @param value the text, or {@code null}
     * @return the stripped text, or {@code null} if it is empty
     */
    @Nullable
    private static String blankToNull(@Nullable final String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /**
     * Returns the button text a provider of a type gets.
     *
     * @param type the type
     * @return the text
     */
    @NotNull
    private static String defaultLabel(@NotNull final ProviderType type) {
        return switch (type) {
            case OIDC -> "Single sign-on";
            case ENTRA -> "Microsoft";
            case DISCORD -> "Discord";
        };
    }

    /**
     * Checks that a user administers the server.
     *
     * @param actor the user
     * @throws ApiException with status 403 otherwise
     */
    static void requireAdministrator(@NotNull final UserEntity actor) {
        if (!actor.active() || !actor.administrator()) {
            throw ApiException.forbidden("Only administrators set up sign-in providers");
        }
    }

    /**
     * Returns whether a method is this source's method of a provider.
     *
     * @param method the method
     * @param key    the provider key
     * @return {@code true} if it is
     */
    public static boolean isProvider(@NotNull final SignInMethodSource.Method method, @NotNull final String key) {
        return ProviderMethods.KIND.equals(method.kind()) && key.equals(method.id());
    }
}
