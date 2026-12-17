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

package de.splatgames.parison.server.identity.secondfactor.persistence;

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
 * One recovery code of an account: the table {@code recovery_code}.
 *
 * <p>Only a salted hash of the code is stored. A used code keeps its row with the time it was used, so the account
 * page can say how many of the ten are left.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RecoveryCodeRepository
 */
@Entity
@Table(name = "recovery_code")
public class RecoveryCodeEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The account.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The salted hash of the code.
     */
    @Column(name = "code_hash", nullable = false, length = 200)
    @Nullable
    private String codeHash;

    /**
     * When the code was made.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * When the code was used, or {@code null} while it is unused.
     */
    @Column(name = "used_at")
    @Nullable
    private Instant usedAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected RecoveryCodeEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates an unused code.
     *
     * @param id        the row id
     * @param userId    the account
     * @param codeHash  the salted hash of the code
     * @param createdAt when it was made
     * @throws NullPointerException if an argument is {@code null}
     */
    public RecoveryCodeEntity(@NotNull final UUID id,
                              @NotNull final UUID userId,
                              @NotNull final String codeHash,
                              @NotNull final Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.codeHash = Objects.requireNonNull(codeHash, "codeHash");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /**
     * Returns the account.
     *
     * @return the account id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns the salted hash of the code.
     *
     * @return the hash
     */
    @NotNull
    public String codeHash() {
        return Objects.requireNonNull(this.codeHash, "codeHash");
    }

    /**
     * Returns when the code was made.
     *
     * @return the time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns when the code was used.
     *
     * @return the time, or {@code null} while it is unused
     */
    @Nullable
    public Instant usedAt() {
        return this.usedAt;
    }

    /**
     * Marks the code as used.
     *
     * @param at when it was used
     * @throws NullPointerException if {@code at} is {@code null}
     */
    public void use(@NotNull final Instant at) {
        this.usedAt = Objects.requireNonNull(at, "at");
    }
}
