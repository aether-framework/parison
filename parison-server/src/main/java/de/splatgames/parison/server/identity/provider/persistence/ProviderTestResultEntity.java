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
 * The last test sign-in of a provider: the table {@code provider_test_result}.
 *
 * <p>One row per provider, keyed by the provider's id; a new test replaces the row, and removing the provider removes
 * it with the database's cascade. The result is the JSON text of what the administrator was shown: what the provider
 * said about the person and what a real sign-in would do, never a token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProviderTestResultRepository
 */
@Entity
@Table(name = "provider_test_result")
public class ProviderTestResultEntity {

    /**
     * The provider.
     */
    @Id
    @Column(name = "provider_id")
    @Nullable
    private UUID providerId;

    /**
     * When the test ended.
     */
    @Column(name = "tested_at", nullable = false)
    @Nullable
    private Instant testedAt;

    /**
     * The administrator who tested, or {@code null} once their account was deleted.
     */
    @Column(name = "tested_by_id")
    @Nullable
    private UUID testedById;

    /**
     * The administrator's display name when they tested.
     */
    @Column(name = "tested_by_name", nullable = false, length = 100)
    @Nullable
    private String testedByName;

    /**
     * The result as JSON text.
     */
    @Column(name = "result", nullable = false)
    @Nullable
    private String result;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProviderTestResultEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Keeps the result of a test.
     *
     * @param providerId   the provider
     * @param testedAt     when the test ended
     * @param testedById   the administrator who tested
     * @param testedByName the administrator's display name
     * @param result       the result as JSON text
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderTestResultEntity(@NotNull final UUID providerId,
                                    @NotNull final Instant testedAt,
                                    @NotNull final UUID testedById,
                                    @NotNull final String testedByName,
                                    @NotNull final String result) {
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.testedAt = Objects.requireNonNull(testedAt, "testedAt");
        this.testedById = Objects.requireNonNull(testedById, "testedById");
        this.testedByName = Objects.requireNonNull(testedByName, "testedByName");
        this.result = Objects.requireNonNull(result, "result");
    }

    /**
     * Returns when the test ended.
     *
     * @return the time
     */
    @NotNull
    public Instant testedAt() {
        return Objects.requireNonNull(this.testedAt, "testedAt");
    }

    /**
     * Returns the administrator who tested.
     *
     * @return the account id, or {@code null} once the account was deleted
     */
    @Nullable
    public UUID testedById() {
        return this.testedById;
    }

    /**
     * Returns the administrator's display name when they tested.
     *
     * @return the name
     */
    @NotNull
    public String testedByName() {
        return Objects.requireNonNull(this.testedByName, "testedByName");
    }

    /**
     * Returns the result.
     *
     * @return the JSON text
     */
    @NotNull
    public String result() {
        return Objects.requireNonNull(this.result, "result");
    }
}
