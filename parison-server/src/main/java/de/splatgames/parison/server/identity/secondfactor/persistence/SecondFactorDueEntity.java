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
 * When an account that must use a second factor was first asked for one: the table {@code second_factor_due}.
 *
 * <p>The grace period of the server's policy runs from this time. A row older than the last change of the policy
 * counts as never asked, so turning the requirement on again gives everyone a new grace period.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SecondFactorDueRepository
 */
@Entity
@Table(name = "second_factor_due")
public class SecondFactorDueEntity {

    /**
     * The account.
     */
    @Id
    @Column(name = "user_id")
    @Nullable
    private UUID userId;

    /**
     * When the account was first asked.
     */
    @Column(name = "asked_at", nullable = false)
    @Nullable
    private Instant askedAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected SecondFactorDueEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates the row of an account.
     *
     * @param userId  the account
     * @param askedAt when it was first asked
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecondFactorDueEntity(@NotNull final UUID userId, @NotNull final Instant askedAt) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.askedAt = Objects.requireNonNull(askedAt, "askedAt");
    }

    /**
     * Returns when the account was first asked.
     *
     * @return the time
     */
    @NotNull
    public Instant askedAt() {
        return Objects.requireNonNull(this.askedAt, "askedAt");
    }

    /**
     * Starts the grace period again.
     *
     * @param at the new time of asking
     * @throws NullPointerException if {@code at} is {@code null}
     */
    public void askAgain(@NotNull final Instant at) {
        this.askedAt = Objects.requireNonNull(at, "at");
    }
}
