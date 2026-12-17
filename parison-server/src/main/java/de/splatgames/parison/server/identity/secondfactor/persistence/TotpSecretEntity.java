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
 * The authenticator app of an account: the table {@code totp_secret}.
 *
 * <p>The shared secret is stored sealed with the server's secret key, so the database alone computes no code. The
 * last accepted time step makes every code single use: a code of that step or an earlier one is refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TotpSecretRepository
 */
@Entity
@Table(name = "totp_secret")
public class TotpSecretEntity {

    /**
     * The account, which has at most one authenticator app.
     */
    @Id
    @Column(name = "user_id")
    @Nullable
    private UUID userId;

    /**
     * The sealed Base32 secret.
     */
    @Column(name = "secret", nullable = false)
    @Nullable
    private String secret;

    /**
     * The last time step a code was accepted for.
     */
    @Column(name = "last_step", nullable = false)
    private long lastStep;

    /**
     * When the app was set up.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected TotpSecretEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates the app of an account.
     *
     * @param userId    the account
     * @param secret    the sealed secret
     * @param lastStep  the step of the code that confirmed the setup, which is used up with it
     * @param createdAt when it was set up
     * @throws NullPointerException if an argument is {@code null}
     */
    public TotpSecretEntity(@NotNull final UUID userId,
                            @NotNull final String secret,
                            final long lastStep,
                            @NotNull final Instant createdAt) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.secret = Objects.requireNonNull(secret, "secret");
        this.lastStep = lastStep;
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
     * Returns the sealed secret.
     *
     * @return the sealed text
     */
    @NotNull
    public String secret() {
        return Objects.requireNonNull(this.secret, "secret");
    }

    /**
     * Returns the last time step a code was accepted for.
     *
     * @return the step
     */
    public long lastStep() {
        return this.lastStep;
    }

    /**
     * Returns when the app was set up.
     *
     * @return the time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Uses up a time step.
     *
     * @param step the step of the accepted code, later than {@link #lastStep()}
     */
    public void use(final long step) {
        this.lastStep = step;
    }
}
