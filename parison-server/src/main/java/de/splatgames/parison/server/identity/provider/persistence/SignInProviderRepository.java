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

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores the sign-in providers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignInProviderEntity
 */
public interface SignInProviderRepository extends JpaRepository<SignInProviderEntity, UUID> {

    /**
     * Finds a provider by its key.
     *
     * @param key the key
     * @return the provider, or empty if there is none with the key
     */
    @NotNull
    Optional<SignInProviderEntity> findByKey(@NotNull final String key);

    /**
     * Returns every provider.
     *
     * @return the providers ordered by label
     */
    @NotNull
    List<SignInProviderEntity> findAllByOrderByLabelAscKeyAsc();

    /**
     * Returns the providers people may sign in with.
     *
     * @return the turned-on providers ordered by label
     */
    @NotNull
    List<SignInProviderEntity> findByEnabledTrueOrderByLabelAscKeyAsc();
}
