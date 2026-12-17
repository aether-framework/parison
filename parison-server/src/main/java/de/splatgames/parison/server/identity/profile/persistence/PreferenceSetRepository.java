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

package de.splatgames.parison.server.identity.profile.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores people's preferences by namespace.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface PreferenceSetRepository extends JpaRepository<PreferenceSetEntity, UUID> {

    /**
     * Returns the preferences of one namespace of a person in one scope.
     *
     * @param userId    the person
     * @param scopeKey  the scope key, see {@link PreferenceSetEntity#scopeKey(UUID)}
     * @param namespace the namespace
     * @return the row, or empty if the person has none there
     */
    @NotNull
    Optional<PreferenceSetEntity> findByUserIdAndScopeKeyAndNamespace(@NotNull final UUID userId,
                                                                      @NotNull final String scopeKey,
                                                                      @NotNull final String namespace);

    /**
     * Returns every namespace of a person in one scope.
     *
     * @param userId   the person
     * @param scopeKey the scope key, see {@link PreferenceSetEntity#scopeKey(UUID)}
     * @return the rows ordered by namespace
     */
    @NotNull
    List<PreferenceSetEntity> findByUserIdAndScopeKeyOrderByNamespaceAsc(@NotNull final UUID userId,
                                                                         @NotNull final String scopeKey);
}
