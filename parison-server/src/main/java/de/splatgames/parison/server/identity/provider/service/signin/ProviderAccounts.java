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

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityRepository;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AccountState;
import de.splatgames.parison.server.identity.account.service.AdministratorGuard;
import de.splatgames.parison.server.identity.provider.persistence.DepartedIdentityRepository;
import de.splatgames.parison.server.identity.provider.persistence.ProviderSessionEntity;
import de.splatgames.parison.server.identity.provider.persistence.ProviderSessionRepository;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import de.splatgames.parison.server.identity.provider.service.ProviderClaims;
import de.splatgames.parison.server.identity.provider.service.ProviderType;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.organization.service.TeamGroups;
import de.splatgames.parison.server.workspace.people.service.People;
import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds, creates and connects the Parison account of a provider account, and applies what the provider says about
 * the person at each sign-in.
 *
 * <h2>Which account signs in</h2>
 * <ol>
 *   <li>The account connected to the provider account (by issuer and subject). A disabled account is refused.</li>
 *   <li>Without one, an account whose address equals the provider's <em>verified</em> address is never signed in or
 *       connected: the sign-in is refused with {@link ProviderRefusal.Reason#LINK_EXISTING}, so the person signs in
 *       to that account first and connects the provider there. An address alone never proves who someone is.</li>
 *   <li>Without either, a provider that allows new accounts creates one, active, with the verified address if no
 *       account has it. A provider account taken from a person removed from the server creates none.</li>
 * </ol>
 *
 * <h2>Conditions</h2>
 * A provider's conditions ({@link #unmet}) apply to every sign-in through it, not only to new accounts: allowed email
 * domains (verified addresses only), a required group, a required Discord server and role. Entra ID's allowed
 * tenants are checked with the ID token. A provider may only allow new accounts with at least one condition.
 *
 * <h2>At each sign-in</h2>
 * The person's teams follow the provider's groups ({@link TeamGroups#sync}), with the provider's choice whether a lost
 * group takes the person out of the team. When the provider names an administrator group, its members become server
 * administrators; losing the group takes administration away when the provider removes on loss, never from the last
 * active administrator. Every step writes the security log.
 *
 * <p>Every public method runs in its own transaction or joins the caller's. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProviderAccounts {

    /**
     * How long a provider sign-in is kept for a back-channel logout; browser sessions end well before.
     */
    public static final Duration SESSION_MEMORY = Duration.ofDays(30);

    /**
     * Stores the connected provider accounts.
     */
    @NotNull
    private final UserIdentityRepository identities;

    /**
     * Stores the provider accounts of removed people.
     */
    @NotNull
    private final DepartedIdentityRepository departed;

    /**
     * Stores the provider sign-ins.
     */
    @NotNull
    private final ProviderSessionRepository sessions;

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Finds free login names.
     */
    @NotNull
    private final People people;

    /**
     * Keeps teams in step with provider groups.
     */
    @NotNull
    private final TeamGroups teams;

    /**
     * Keeps the last administrator.
     */
    @NotNull
    private final AdministratorGuard guard;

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
     * @param identities stores the connected provider accounts
     * @param departed   stores the provider accounts of removed people
     * @param sessions   stores the provider sign-ins
     * @param users      stores accounts
     * @param people     finds free login names
     * @param teams      keeps teams in step with provider groups
     * @param guard      keeps the last administrator
     * @param events     writes the security log
     * @param clock      the source of timestamps and ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderAccounts(@NotNull final UserIdentityRepository identities,
                            @NotNull final DepartedIdentityRepository departed,
                            @NotNull final ProviderSessionRepository sessions,
                            @NotNull final UserRepository users,
                            @NotNull final People people,
                            @NotNull final TeamGroups teams,
                            @NotNull final AdministratorGuard guard,
                            @NotNull final SecurityEvents events,
                            @NotNull final Clock clock) {
        this.identities = Objects.requireNonNull(identities, "identities");
        this.departed = Objects.requireNonNull(departed, "departed");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.users = Objects.requireNonNull(users, "users");
        this.people = Objects.requireNonNull(people, "people");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells which of a provider's conditions a provider account does not meet.
     *
     * @param provider the provider
     * @param claims   what the provider said
     * @return {@code domain}, {@code group}, {@code server} or {@code role} for the first unmet condition, or
     *         {@code null} if every condition is met
     */
    @Nullable
    public static String unmet(@NotNull final SignInProviderEntity provider, @NotNull final ProviderClaims claims) {
        if (!provider.allowedDomains().isEmpty() && !provider.allowedDomains().contains(claims.verifiedDomain())) {
            return "domain";
        }
        final boolean discord = ProviderType.DISCORD.name().equals(provider.type());
        if (!discord && provider.requiredGroup() != null && !claims.groups().contains(provider.requiredGroup())) {
            return "group";
        }
        if (discord && provider.guildId() != null && !claims.member()) {
            return "server";
        }
        if (discord && provider.requiredRole() != null && !claims.groups().contains(provider.requiredRole())) {
            return "role";
        }
        return null;
    }

    /**
     * Tells whether a provider has a condition, which it needs before it may create accounts.
     *
     * @param type           the provider's type
     * @param allowedDomains the allowed email domains
     * @param requiredGroup  the required group, or {@code null}
     * @param guildId        the required Discord server, or {@code null}
     * @return {@code true} if at least one condition limits who may sign in
     */
    public static boolean guarded(@NotNull final ProviderType type,
                                  @NotNull final List<String> allowedDomains,
                                  @Nullable final String requiredGroup,
                                  @Nullable final String guildId) {
        return switch (type) {
            case ENTRA -> true;
            case DISCORD -> guildId != null || !allowedDomains.isEmpty();
            case OIDC -> requiredGroup != null || !allowedDomains.isEmpty();
        };
    }

    /**
     * Finds or creates the account a provider account signs in to, and records the sign-in.
     *
     * @param provider the provider
     * @param claims   what the provider said
     * @return the account, active
     * @throws ProviderRefusal if the sign-in is refused; the refusal is in the security log
     */
    @NotNull
    @Transactional
    public UserEntity signIn(@NotNull final SignInProviderEntity provider, @NotNull final ProviderClaims claims) {
        final Optional<UserIdentityEntity> connected = this.identities.findByProviderIdAndIssuerAndSubject(
                provider.id(), claims.issuer(), claims.subject());
        final UserEntity user;
        final UserIdentityEntity identity;
        if (connected.isPresent()) {
            identity = connected.get();
            user = this.users.findById(identity.userId()).orElseThrow(() -> this.refuse(provider, null,
                    ProviderRefusal.Reason.UNKNOWN, "The connected account is gone"));
            if (!user.active()) {
                throw this.refuse(provider, user, ProviderRefusal.Reason.DISABLED, "The account is not active");
            }
            final String unmet = unmet(provider, claims);
            if (unmet != null) {
                throw this.refuse(provider, user, ProviderRefusal.Reason.NOT_ALLOWED, "Condition not met: " + unmet);
            }
        } else {
            if (this.departed.existsByProviderIdAndIssuerAndSubject(provider.id(), claims.issuer(),
                    claims.subject())) {
                throw this.refuse(provider, null, ProviderRefusal.Reason.REMOVED, "The provider account belonged to "
                        + "a person removed from the server");
            }
            final Optional<UserEntity> sameAddress = claims.emailVerified() && claims.email() != null
                    ? this.users.findByEmail(claims.email()) : Optional.empty();
            if (sameAddress.isPresent()) {
                throw this.refuse(provider, sameAddress.get(), ProviderRefusal.Reason.LINK_EXISTING, "An account "
                        + "has the provider's verified address; it is never connected by the address alone");
            }
            if (!provider.allowNewAccounts()) {
                throw this.refuse(provider, null, ProviderRefusal.Reason.UNKNOWN, "No account is connected");
            }
            final String unmet = unmet(provider, claims);
            if (unmet != null || !guarded(ProviderType.valueOf(provider.type()), provider.allowedDomains(),
                    provider.requiredGroup(), provider.guildId())) {
                throw this.refuse(provider, null, ProviderRefusal.Reason.NOT_ALLOWED, "Condition not met: "
                        + Objects.requireNonNullElse(unmet, "none set"));
            }
            user = this.create(provider, claims);
            identity = this.connect(user, provider, claims, "new-account");
        }
        this.signedIn(provider, user, identity, claims);
        return user;
    }

    /**
     * Records a sign-in of an account whose provider account was just connected, such as by an invitation.
     *
     * @param provider the provider
     * @param user     the account, active
     * @param claims   what the provider said
     */
    @Transactional
    public void signedIn(@NotNull final SignInProviderEntity provider,
                         @NotNull final UserEntity user,
                         @NotNull final ProviderClaims claims) {
        final UserEntity current = this.users.findById(user.id()).orElseThrow();
        final UserIdentityEntity identity = this.identities.findByProviderIdAndIssuerAndSubject(provider.id(),
                claims.issuer(), claims.subject()).orElseThrow();
        this.signedIn(provider, current, identity, claims);
    }

    /**
     * Connects a provider account to an account, such as when an invitation is accepted or a person connects it
     * while signed in.
     *
     * @param user     the account
     * @param provider the provider
     * @param claims   what the provider said
     * @param how      how it was connected, for the security log: {@code invitation} or {@code account}
     * @throws ProviderRefusal if the provider account belongs to another account, the account has another account
     *                         of the provider, or a condition is not met
     */
    @Transactional
    public void bind(@NotNull final UserEntity user,
                     @NotNull final SignInProviderEntity provider,
                     @NotNull final ProviderClaims claims,
                     @NotNull final String how) {
        final Optional<UserIdentityEntity> owner = this.identities.findByProviderIdAndIssuerAndSubject(provider.id(),
                claims.issuer(), claims.subject());
        if (owner.isPresent()) {
            if (owner.get().userId().equals(user.id())) {
                return;
            }
            throw this.refuse(provider, user, ProviderRefusal.Reason.TAKEN, "The provider account is connected to "
                    + "another account");
        }
        if (this.identities.findByProviderIdAndUserId(provider.id(), user.id()).isPresent()) {
            throw this.refuse(provider, user, ProviderRefusal.Reason.ALREADY, "The account has another account of "
                    + "this provider");
        }
        final String unmet = unmet(provider, claims);
        if (unmet != null) {
            throw this.refuse(provider, user, ProviderRefusal.Reason.NOT_ALLOWED, "Condition not met: " + unmet);
        }
        this.connect(user, provider, claims, how);
    }

    /**
     * Checks that a provider account is the one connected to an account, for confirming it is the person.
     *
     * @param user     the account
     * @param provider the provider
     * @param claims   what the provider said
     * @throws ProviderRefusal if it is not
     */
    @Transactional(readOnly = true)
    public void requireOwn(@NotNull final UserEntity user,
                           @NotNull final SignInProviderEntity provider,
                           @NotNull final ProviderClaims claims) {
        final boolean own = this.identities.findByProviderIdAndIssuerAndSubject(provider.id(), claims.issuer(),
                claims.subject()).map(identity -> identity.userId().equals(user.id())).orElse(false);
        if (!own) {
            throw new ProviderRefusal(ProviderRefusal.Reason.MISMATCH, "Another provider account");
        }
    }

    /**
     * Keeps a browser sign-in so the provider can end it, and forgets sign-ins older than {@link #SESSION_MEMORY}.
     *
     * @param provider the provider
     * @param user     the account
     * @param claims   what the provider said
     * @return the id the browser's session carries
     */
    @NotNull
    @Transactional
    public UUID remember(@NotNull final SignInProviderEntity provider,
                         @NotNull final UserEntity user,
                         @NotNull final ProviderClaims claims) {
        final Instant now = this.clock.instant();
        this.sessions.deleteOlderThan(now.minus(SESSION_MEMORY));
        final UUID id = UUID.fromString(OrderedIds.next(this.clock));
        this.sessions.save(new ProviderSessionEntity(id, provider.id(), user.id(), claims.subject(), claims.sid(),
                now));
        return id;
    }

    /**
     * Tells what a sign-in with a provider account would do, without doing it, for the test sign-in.
     *
     * @param provider the provider
     * @param claims   what the provider said
     * @return the outcome and the account it concerns
     */
    @NotNull
    @Transactional(readOnly = true)
    public Preview preview(@NotNull final SignInProviderEntity provider, @NotNull final ProviderClaims claims) {
        final Optional<UserIdentityEntity> connected = this.identities.findByProviderIdAndIssuerAndSubject(
                provider.id(), claims.issuer(), claims.subject());
        final String unmet = unmet(provider, claims);
        if (connected.isPresent()) {
            final UserEntity user = this.users.findById(connected.get().userId()).orElse(null);
            if (user == null || !user.active()) {
                return new Preview("disabled", user == null ? null : user.username(), unmet);
            }
            return new Preview(unmet == null ? "signs-in" : "not-allowed", user.username(), unmet);
        }
        if (this.departed.existsByProviderIdAndIssuerAndSubject(provider.id(), claims.issuer(), claims.subject())) {
            return new Preview("removed", null, unmet);
        }
        if (claims.emailVerified() && claims.email() != null) {
            final Optional<UserEntity> same = this.users.findByEmail(claims.email());
            if (same.isPresent()) {
                return new Preview("link-existing", same.get().username(), unmet);
            }
        }
        if (!provider.allowNewAccounts()) {
            return new Preview("unknown", null, unmet);
        }
        return new Preview(unmet == null ? "creates-account" : "not-allowed", null, unmet);
    }

    /**
     * Applies what the provider says at a sign-in: the name, the teams and administration. The sign-in itself is
     * recorded once it finishes, after a second step if one follows.
     *
     * @param provider the provider
     * @param user     the account, active
     * @param identity the connection
     * @param claims   what the provider said
     */
    private void signedIn(@NotNull final SignInProviderEntity provider,
                          @NotNull final UserEntity user,
                          @NotNull final UserIdentityEntity identity,
                          @NotNull final ProviderClaims claims) {
        final Instant now = this.clock.instant();
        identity.signedIn(cut(claims.shownName(), 254), now);
        this.identities.save(identity);
        this.teams.sync(user, provider.key(), claims.groups(), provider.removeOnLoss());
        this.administration(provider, user, claims);
    }

    /**
     * Grants or takes server administration by the provider's administrator group: a member gets it, and loses it
     * at the first sign-in outside the group, whatever the team setting says; an administration granted in Parison
     * or through another provider is never taken.
     *
     * @param provider the provider
     * @param user     the account
     * @param claims   what the provider said
     */
    private void administration(@NotNull final SignInProviderEntity provider,
                                @NotNull final UserEntity user,
                                @NotNull final ProviderClaims claims) {
        final String group = provider.administratorGroup();
        if (group == null) {
            return;
        }
        final boolean member = claims.groups().contains(group);
        if (member && !user.administrator()) {
            user.grantAdministrationThrough(provider.key());
            this.users.saveAndFlush(user);
            this.events.event(SecurityEventKind.ADMINISTRATOR_GRANTED).subject(user)
                    .detail("provider", provider.key()).detail("group", group).record();
        } else if (!member && user.administrator() && provider.key().equals(user.administratorProvider())
                && this.users.countByStateAndAdministrator(AccountState.ACTIVE, true) > 1) {
            this.guard.requireAnother(null, user, AdministratorGuard.Change.REVOKE);
            user.changeAdministrator(false);
            this.users.saveAndFlush(user);
            this.events.event(SecurityEventKind.ADMINISTRATOR_REVOKED).subject(user)
                    .detail("provider", provider.key()).detail("group", group).record();
        }
    }

    /**
     * Creates an account for a provider account.
     *
     * @param provider the provider
     * @param claims   what the provider said
     * @return the account, active, without a password
     */
    @NotNull
    private UserEntity create(@NotNull final SignInProviderEntity provider, @NotNull final ProviderClaims claims) {
        final String local = claims.email() == null ? null : claims.email().substring(0, Math.max(0,
                claims.email().indexOf('@')));
        String displayName = cut(claims.name() != null ? claims.name() : claims.username() != null ? claims.username()
                : local, Names.MAX_LENGTH);
        if (displayName == null || displayName.isBlank()) {
            displayName = "Person from " + provider.label();
        }
        final String username = this.people.freeUsername(claims.username() != null ? claims.username() : displayName);
        final UserEntity created = new UserEntity(UUID.fromString(OrderedIds.next(this.clock)), username,
                displayName.strip(), null, false, this.clock.instant());
        created.changeState(AccountState.ACTIVE);
        if (claims.emailVerified() && claims.email() != null && claims.email().length() <= 254
                && this.users.findByEmail(claims.email()).isEmpty()) {
            created.changeEmail(claims.email());
        }
        final UserEntity saved = this.users.saveAndFlush(created);
        this.events.event(SecurityEventKind.ACCOUNT_CREATED).subject(saved).detail("state", saved.state())
                .detail("administrator", false).detail("provider", provider.key()).record();
        return saved;
    }

    /**
     * Stores a connection and writes it to the security log.
     *
     * @param user     the account
     * @param provider the provider
     * @param claims   what the provider said
     * @param how      how it was connected
     * @return the connection
     */
    @NotNull
    private UserIdentityEntity connect(@NotNull final UserEntity user,
                                       @NotNull final SignInProviderEntity provider,
                                       @NotNull final ProviderClaims claims,
                                       @NotNull final String how) {
        final UserIdentityEntity identity = this.identities.saveAndFlush(new UserIdentityEntity(
                UUID.fromString(OrderedIds.next(this.clock)), user.id(), provider.id(), claims.issuer(),
                claims.subject(), cut(claims.shownName(), 254), this.clock.instant()));
        // A provider account of a person removed from the server may come back with a new invitation; the log
        // says so, so an administrator sees it.
        this.events.event(SecurityEventKind.IDENTITY_LINKED).self(user).detail("provider", provider.key())
                .detail("how", how).detail("departed", this.departed.existsByProviderIdAndIssuerAndSubject(
                        provider.id(), claims.issuer(), claims.subject()) ? Boolean.TRUE : null).record();
        return identity;
    }

    /**
     * Writes a refused sign-in to the security log and builds the refusal.
     *
     * @param provider the provider
     * @param subject  the account concerned, or {@code null}
     * @param reason   why
     * @param message  what happened
     * @return the refusal to throw
     */
    @NotNull
    private ProviderRefusal refuse(@NotNull final SignInProviderEntity provider,
                                   @Nullable final UserEntity subject,
                                   @NotNull final ProviderRefusal.Reason reason,
                                   @NotNull final String message) {
        this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(subject).detail("method", "provider")
                .detail("provider", provider.key()).detail("reason", reason.code()).recordAlone();
        return new ProviderRefusal(reason, message);
    }

    /**
     * Cuts a text to a length.
     *
     * @param text   the text, or {@code null}
     * @param length the longest allowed length
     * @return the text, cut, or {@code null}
     */
    @Nullable
    private static String cut(@Nullable final String text, final int length) {
        return text == null || text.length() <= length ? text : text.substring(0, length);
    }

    /**
     * What a sign-in would do.
     *
     * @param outcome  {@code signs-in}, {@code creates-account}, {@code link-existing}, {@code unknown},
     *                 {@code not-allowed}, {@code disabled} or {@code removed}
     * @param username the account concerned, or {@code null}
     * @param unmet    the first unmet condition ({@code domain}, {@code group}, {@code server}, {@code role}), or
     *                 {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Preview(@NotNull String outcome, @Nullable String username, @Nullable String unmet)
            implements Serializable {
    }
}
