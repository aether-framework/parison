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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityRepository;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethodSource;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethods;
import de.splatgames.parison.server.identity.provider.dto.ProviderViews;
import de.splatgames.parison.server.identity.provider.persistence.ProviderSessionRepository;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderRepository;
import de.splatgames.parison.server.identity.provider.service.ProviderType;
import de.splatgames.parison.server.identity.provider.service.Providers;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The provider accounts the signed-in person connected: "which providers can I sign in with?".
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Connecting starts a sign-in at the provider ({@link ProviderSignIn.Intent#CONNECT}); disconnecting is
 *       immediate. Both change how the person signs in, so both need a factor proven in the last minutes
 *       ({@link SecondFactors#requireFresh()}).</li>
 *   <li>A provider account that is the person's only way to sign in cannot be disconnected; they set a password or
 *       add a passkey first.</li>
 *   <li>Disconnecting writes {@link SecurityEventKind#IDENTITY_UNLINKED} and forgets the provider sign-ins of the
 *       account, so the provider can no longer end its sessions; the sessions themselves go on.</li>
 * </ul>
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class OwnIdentities {

    /**
     * Stores the connected provider accounts.
     */
    @NotNull
    private final UserIdentityRepository identities;

    /**
     * Stores the providers.
     */
    @NotNull
    private final SignInProviderRepository providers;

    /**
     * Stores the provider sign-ins.
     */
    @NotNull
    private final ProviderSessionRepository sessions;

    /**
     * Names every way an account signs in.
     */
    @NotNull
    private final SignInMethods methods;

    /**
     * Requires a fresh factor.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the service.
     *
     * @param identities stores the connected provider accounts
     * @param providers  stores the providers
     * @param sessions   stores the provider sign-ins
     * @param methods    names every way an account signs in
     * @param factors    requires a fresh factor
     * @param events     writes the security log
     * @throws NullPointerException if an argument is {@code null}
     */
    public OwnIdentities(@NotNull final UserIdentityRepository identities,
                         @NotNull final SignInProviderRepository providers,
                         @NotNull final ProviderSessionRepository sessions,
                         @NotNull final SignInMethods methods,
                         @NotNull final SecondFactors factors,
                         @NotNull final SecurityEvents events) {
        this.identities = Objects.requireNonNull(identities, "identities");
        this.providers = Objects.requireNonNull(providers, "providers");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.methods = Objects.requireNonNull(methods, "methods");
        this.factors = Objects.requireNonNull(factors, "factors");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Returns the person's connected provider accounts and the providers they may still connect.
     *
     * @param user the signed-in account
     * @return the accounts and providers
     */
    @NotNull
    @Transactional(readOnly = true)
    public ProviderViews.Identities list(@NotNull final UserEntity user) {
        final Map<UUID, SignInProviderEntity> all = this.providers.findAll().stream()
                .collect(Collectors.toMap(SignInProviderEntity::id, Function.identity()));
        final List<SignInMethodSource.Method> ways = this.methods.of(user);
        final boolean providerOnly = this.factors.providerOnly(user.username());
        final List<ProviderViews.Identity> connected = new ArrayList<>();
        for (final UserIdentityEntity identity : this.identities.findByUserIdOrderByLinkedAtAsc(user.id())) {
            final SignInProviderEntity provider = all.get(identity.providerId());
            if (provider == null) {
                continue;
            }
            final boolean onlyWay = ways.stream().allMatch(way -> Providers.isProvider(way, provider.key()));
            connected.add(new ProviderViews.Identity(provider.key(), provider.label(), provider.icon(),
                    provider.enabled(), identity.name(), identity.linkedAt(), identity.lastSignInAt(), onlyWay,
                    confirms(provider) && providerOnly));
        }
        final Set<String> keys = connected.stream().map(ProviderViews.Identity::provider).collect(Collectors.toSet());
        final List<ProviderViews.Available> available = this.providers.findByEnabledTrueOrderByLabelAscKeyAsc()
                .stream().filter(provider -> !keys.contains(provider.key()))
                .map(provider -> new ProviderViews.Available(provider.key(), provider.label(), provider.icon()))
                .toList();
        return new ProviderViews.Identities(List.copyOf(connected), available);
    }

    /**
     * Checks that the person may start connecting a provider.
     *
     * @param user the signed-in account
     * @param key  the provider key
     * @throws ApiException with status 403 without a fresh proof, 404 if there is no such provider, 409 if it is
     *                      turned off or the person connected an account of it already
     */
    @Transactional(readOnly = true)
    public void requireConnectable(@NotNull final UserEntity user, @NotNull final String key) {
        final SignInProviderEntity provider = this.providers.findByKey(key)
                .orElseThrow(() -> ApiException.notFound("There is no sign-in provider " + key));
        this.factors.requireFresh();
        if (!provider.enabled()) {
            throw ApiException.conflict(provider.label() + " is turned off for signing in");
        }
        if (this.identities.findByProviderIdAndUserId(provider.id(), user.id()).isPresent()) {
            throw ApiException.conflict("You connected an account of " + provider.label() + " already; disconnect "
                    + "it first to connect another");
        }
    }

    /**
     * Checks that the person may confirm it is them through a provider.
     *
     * @param user the signed-in account
     * @param key  the provider key
     * @throws ApiException with status 404 if the person connected no account of the provider, 409 if it is turned
     *                      off, is Discord, or the person has a password, an authenticator app or a passkey to
     *                      confirm with instead
     */
    @Transactional(readOnly = true)
    public void requireConfirmable(@NotNull final UserEntity user, @NotNull final String key) {
        final SignInProviderEntity provider = this.providers.findByKey(key)
                .filter(found -> this.identities.findByProviderIdAndUserId(found.id(), user.id()).isPresent())
                .orElseThrow(() -> ApiException.notFound("You connected no account of " + key));
        if (!provider.enabled()) {
            throw ApiException.conflict(provider.label() + " is turned off for signing in");
        }
        if (!confirms(provider)) {
            throw ApiException.conflict(provider.label() + " cannot tell whether you signed in again just now; "
                    + "confirm another way");
        }
        if (!this.factors.providerOnly(user.username())) {
            throw ApiException.conflict("Confirm it is you with your password, your authenticator app or a passkey");
        }
    }

    /**
     * Tells whether a provider can confirm who a person is: it is turned on and says when the person last signed in
     * there ({@code auth_time}), which Discord does not.
     *
     * @param provider the provider
     * @return {@code true} if it can
     */
    static boolean confirms(@NotNull final SignInProviderEntity provider) {
        return provider.enabled() && ProviderType.valueOf(provider.type()).openIdConnect();
    }

    /**
     * Disconnects a provider account from the signed-in account.
     *
     * @param user the signed-in account
     * @param key  the provider key
     * @throws ApiException with status 403 without a fresh proof, 404 if the person connected no account of the
     *                      provider, 409 if it is their only way to sign in
     */
    @Transactional
    public void disconnect(@NotNull final UserEntity user, @NotNull final String key) {
        this.factors.requireFresh();
        final SignInProviderEntity provider = this.providers.findByKey(key)
                .orElseThrow(() -> ApiException.notFound("You connected no account of " + key));
        final UserIdentityEntity identity = this.identities.findByProviderIdAndUserId(provider.id(), user.id())
                .orElseThrow(() -> ApiException.notFound("You connected no account of " + provider.label()));
        final boolean other = this.methods.of(user).stream().anyMatch(way -> !Providers.isProvider(way, key));
        if (!other) {
            throw ApiException.conflict(provider.label() + " is the only way you sign in. Set a password or add a "
                    + "passkey first");
        }
        this.identities.delete(identity);
        this.sessions.deleteByProviderAndUser(provider.id(), user.id());
        this.events.event(SecurityEventKind.IDENTITY_UNLINKED).self(user).detail("provider", key)
                .detail("how", "account").record();
    }
}
