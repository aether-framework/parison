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

package de.splatgames.parison.server.identity.account.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores personal API tokens.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ApiTokenEntity
 */
public interface ApiTokenRepository extends JpaRepository<ApiTokenEntity, UUID> {

    /**
     * Returns the token with a hash.
     *
     * @param tokenHash the SHA-256 hash of the token
     * @return the token, or empty if no token has that hash
     */
    @NotNull
    Optional<ApiTokenEntity> findByTokenHash(@NotNull final String tokenHash);

    /**
     * Returns the tokens of a user.
     *
     * @param userId the user
     * @return the tokens, oldest first
     */
    @NotNull
    List<ApiTokenEntity> findByUserIdOrderByCreatedAtAsc(@NotNull final UUID userId);

    /**
     * Deletes every token of a user.
     *
     * @param userId the user
     * @return the number of deleted tokens
     */
    long deleteByUserId(@NotNull final UUID userId);
}
