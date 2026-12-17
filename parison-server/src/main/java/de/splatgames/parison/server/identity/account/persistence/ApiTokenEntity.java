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

import de.splatgames.parison.server.identity.account.service.signin.TokenService;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A stored personal API token: the table {@code api_token}.
 *
 * <p>Only the SHA-256 hash of the token is stored; whoever reads the database cannot use it. The prefix, the first
 * characters of the token, lets a user tell their tokens apart.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenService
 */
@Entity
@Table(name = "api_token")
public class ApiTokenEntity {

    /**
     * The token id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The user the token acts for.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The name the user gave the token.
     */
    @Column(name = "name", nullable = false, length = 100)
    @Nullable
    private String name;

    /**
     * The SHA-256 hash of the token, as 64 lower-case hex digits.
     */
    @Column(name = "token_hash", nullable = false, length = 64)
    @Nullable
    private String tokenHash;

    /**
     * The first characters of the token.
     */
    @Column(name = "token_prefix", nullable = false, length = 16)
    @Nullable
    private String tokenPrefix;

    /**
     * When the token was created.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * When the token was last used, or {@code null} if never.
     */
    @Column(name = "last_used_at")
    @Nullable
    private Instant lastUsedAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ApiTokenEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a token record.
     *
     * @param id          the token id
     * @param userId      the user the token acts for
     * @param name        the name the user gave it
     * @param tokenHash   the SHA-256 hash of the token
     * @param tokenPrefix the first characters of the token
     * @param now         the creation time
     * @throws NullPointerException if an argument is {@code null}
     */
    public ApiTokenEntity(@NotNull final UUID id,
                          @NotNull final UUID userId,
                          @NotNull final String name,
                          @NotNull final String tokenHash,
                          @NotNull final String tokenPrefix,
                          @NotNull final Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.name = Objects.requireNonNull(name, "name");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash");
        this.tokenPrefix = Objects.requireNonNull(tokenPrefix, "tokenPrefix");
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    /**
     * Returns the token id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the user the token acts for.
     *
     * @return the user id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns the name the user gave the token.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return Objects.requireNonNull(this.name, "name");
    }

    /**
     * Returns the first characters of the token.
     *
     * @return the prefix, for example {@code pat_3fA9xQ2b}
     */
    @NotNull
    public String tokenPrefix() {
        return Objects.requireNonNull(this.tokenPrefix, "tokenPrefix");
    }

    /**
     * Returns when the token was created.
     *
     * @return the creation time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns when the token was last used.
     *
     * @return the time, or {@code null} if it was never used
     */
    @Nullable
    public Instant lastUsedAt() {
        return this.lastUsedAt;
    }

    /**
     * Records a use of the token.
     *
     * @param now the time of use
     */
    public void markUsed(@NotNull final Instant now) {
        this.lastUsedAt = now;
    }
}
