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
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityRepository;
import de.splatgames.parison.server.identity.provider.persistence.DepartedIdentityEntity;
import de.splatgames.parison.server.identity.provider.persistence.DepartedIdentityRepository;
import de.splatgames.parison.server.identity.provider.persistence.ProviderSessionRepository;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderRepository;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.people.service.PersonDeparture;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Takes a person's connected provider accounts away when they are removed from the server.
 *
 * <p>Each provider account is disconnected and remembered as belonging to a removed person, so its next sign-in
 * neither reaches the account nor creates a new one; letting the person back in does not reconnect it (a new
 * invitation does). Deleting the account forgets the remembered ones. Each removal writes
 * {@link SecurityEventKind#IDENTITY_UNLINKED} with the administrator as actor. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class IdentityDeparture implements PersonDeparture {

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
     * Stores the providers.
     */
    @NotNull
    private final SignInProviderRepository providers;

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
     * Creates the component.
     *
     * @param identities stores the connected provider accounts
     * @param departed   stores the provider accounts of removed people
     * @param sessions   stores the provider sign-ins
     * @param providers  stores the providers
     * @param events     writes the security log
     * @param clock      the source of timestamps and ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public IdentityDeparture(@NotNull final UserIdentityRepository identities,
                             @NotNull final DepartedIdentityRepository departed,
                             @NotNull final ProviderSessionRepository sessions,
                             @NotNull final SignInProviderRepository providers,
                             @NotNull final SecurityEvents events,
                             @NotNull final Clock clock) {
        this.identities = Objects.requireNonNull(identities, "identities");
        this.departed = Objects.requireNonNull(departed, "departed");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.providers = Objects.requireNonNull(providers, "providers");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * {@inheritDoc}
     *
     * @param actor {@inheritDoc}
     * @param user  {@inheritDoc}
     */
    @Override
    public void depart(@NotNull final UserEntity actor, @NotNull final UserEntity user) {
        for (final UserIdentityEntity identity : this.identities.findByUserIdOrderByLinkedAtAsc(user.id())) {
            this.departed.save(new DepartedIdentityEntity(UUID.fromString(OrderedIds.next(this.clock)), user.id(),
                    identity.providerId(), identity.issuer(), identity.subject(), this.clock.instant()));
            this.sessions.deleteByProviderAndUser(identity.providerId(), user.id());
            this.identities.delete(identity);
            this.events.event(SecurityEventKind.IDENTITY_UNLINKED).actor(actor).subject(user)
                    .detail("provider", this.providers.findById(identity.providerId())
                            .map(provider -> provider.key()).orElse(null))
                    .detail("how", "removed").record();
        }
        this.identities.flush();
    }
}
