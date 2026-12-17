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
 * A provider account taken from a person who was removed from the server: the table {@code departed_identity}.
 *
 * <p>It keeps the provider account from creating a new account at its next sign-in, which would undo the removal.
 * Deleting the person's account deletes the row too. The entity never changes once stored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DepartedIdentityRepository
 */
@Entity
@Table(name = "departed_identity")
public class DepartedIdentityEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The removed person's account.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The provider.
     */
    @Column(name = "provider_id", nullable = false)
    @Nullable
    private UUID providerId;

    /**
     * The issuer that vouched for the subject.
     */
    @Column(name = "issuer", nullable = false, length = 500)
    @Nullable
    private String issuer;

    /**
     * The provider's id of the person.
     */
    @Column(name = "subject", nullable = false, length = 255)
    @Nullable
    private String subject;

    /**
     * When the person was removed.
     */
    @Column(name = "departed_at", nullable = false)
    @Nullable
    private Instant departedAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected DepartedIdentityEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Remembers a provider account of a removed person.
     *
     * @param id         the row id
     * @param userId     the account
     * @param providerId the provider
     * @param issuer     the issuer
     * @param subject    the provider's id of the person
     * @param now        the current time
     * @throws NullPointerException if an argument is {@code null}
     */
    public DepartedIdentityEntity(@NotNull final UUID id,
                                  @NotNull final UUID userId,
                                  @NotNull final UUID providerId,
                                  @NotNull final String issuer,
                                  @NotNull final String subject,
                                  @NotNull final Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.issuer = Objects.requireNonNull(issuer, "issuer");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.departedAt = Objects.requireNonNull(now, "now");
    }

    /**
     * Returns the removed person's account.
     *
     * @return the account id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }
}
