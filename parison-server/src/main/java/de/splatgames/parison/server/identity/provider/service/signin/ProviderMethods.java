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

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityRepository;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethodSource;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderRepository;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The sign-in providers as ways to sign in: every turned-on provider is offered on the sign-in page and on
 * invitations, and an account can sign in with each turned-on provider it connected.
 *
 * <p>Each method has kind {@code PROVIDER}, the provider key as id, its button text as label and its icon. The source
 * comes after the password and passkeys. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
@Order(20)
public class ProviderMethods implements SignInMethodSource {

    /**
     * The kind of every method of this source.
     */
    public static final String KIND = "PROVIDER";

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
     * Creates the source.
     *
     * @param providers  stores the providers
     * @param identities stores the connected provider accounts
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderMethods(@NotNull final SignInProviderRepository providers,
                           @NotNull final UserIdentityRepository identities) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.identities = Objects.requireNonNull(identities, "identities");
    }

    /**
     * {@inheritDoc}
     *
     * @return every turned-on provider, ordered by label
     */
    @NotNull
    @Unmodifiable
    @Override
    @Transactional(readOnly = true)
    public List<Method> offered() {
        return this.providers.findByEnabledTrueOrderByLabelAscKeyAsc().stream().map(ProviderMethods::method).toList();
    }

    /**
     * {@inheritDoc}
     *
     * @param user {@inheritDoc}
     * @return the turned-on providers the account connected, ordered by label
     */
    @NotNull
    @Unmodifiable
    @Override
    @Transactional(readOnly = true)
    public List<Method> of(@NotNull final UserEntity user) {
        final List<UserIdentityEntity> connected = this.identities.findByUserIdOrderByLinkedAtAsc(user.id());
        if (connected.isEmpty()) {
            return List.of();
        }
        final Set<UUID> ids = connected.stream().map(UserIdentityEntity::providerId).collect(Collectors.toSet());
        return this.providers.findByEnabledTrueOrderByLabelAscKeyAsc().stream()
                .filter(provider -> ids.contains(provider.id())).map(ProviderMethods::method).toList();
    }

    /**
     * Describes a provider as a way to sign in.
     *
     * @param provider the provider
     * @return the method
     */
    @NotNull
    static Method method(@NotNull final SignInProviderEntity provider) {
        return new Method(KIND, provider.key(), provider.label(), provider.icon());
    }
}
