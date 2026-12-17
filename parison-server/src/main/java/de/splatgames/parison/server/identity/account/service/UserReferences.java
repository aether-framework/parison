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

package de.splatgames.parison.server.identity.account.service;

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns stored user ids into the {@link AccountViews.UserReference}s the API shows where it says who did something.
 *
 * <p>Lists resolve all their ids with one query. Disabled accounts are still shown: what they did stays theirs.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class UserReferences {

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Creates the component.
     *
     * @param users stores accounts
     * @throws NullPointerException if {@code users} is {@code null}
     */
    public UserReferences(@NotNull final UserRepository users) {
        this.users = Objects.requireNonNull(users, "users");
    }

    /**
     * Returns the references of several users.
     *
     * @param ids the user ids; {@code null} elements are ignored
     * @return the reference per id; ids without an account are missing
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<UUID, AccountViews.UserReference> of(@NotNull final Collection<UUID> ids) {
        final Set<UUID> wanted = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (wanted.isEmpty()) {
            return Map.of();
        }
        final Map<UUID, AccountViews.UserReference> references = new HashMap<>();
        for (final UserEntity user : this.users.findAllById(wanted)) {
            references.put(user.id(), AccountMapper.userReference(user));
        }
        return Map.copyOf(references);
    }

    /**
     * Returns the reference of one user.
     *
     * @param id the user id, or {@code null} if no user is recorded
     * @return the reference, or {@code null} if {@code id} is {@code null} or has no account
     */
    @Nullable
    @Transactional(readOnly = true)
    public AccountViews.UserReference find(@Nullable final UUID id) {
        return id == null ? null : this.users.findById(id).map(AccountMapper::userReference).orElse(null);
    }
}
