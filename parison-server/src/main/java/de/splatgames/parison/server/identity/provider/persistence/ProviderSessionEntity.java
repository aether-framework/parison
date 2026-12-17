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
 * A browser sign-in through a provider, kept so the provider can end it: the table {@code provider_session}.
 *
 * <p>The browser's session carries this row's id as an attribute. The provider's back-channel logout names the
 * sign-in by the provider's session id ({@code sid}) or by the person's subject; both lead here, and from here to the
 * browser sessions to end. The entity never changes once stored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProviderSessionRepository
 */
@Entity
@Table(name = "provider_session")
public class ProviderSessionEntity {

    /**
     * The row id, a version 7 UUID, also stored in the browser's session.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The provider.
     */
    @Column(name = "provider_id", nullable = false)
    @Nullable
    private UUID providerId;

    /**
     * The Parison account that signed in.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The provider's id of the person.
     */
    @Column(name = "subject", nullable = false, length = 255)
    @Nullable
    private String subject;

    /**
     * The provider's id of its own session, or {@code null} if it sent none.
     */
    @Column(name = "sid", length = 255)
    @Nullable
    private String sid;

    /**
     * When the browser signed in.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProviderSessionEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Records a sign-in.
     *
     * @param id         the row id
     * @param providerId the provider
     * @param userId     the account
     * @param subject    the provider's id of the person
     * @param sid        the provider's session id, or {@code null}
     * @param now        the current time
     * @throws NullPointerException if a required argument is {@code null}
     */
    public ProviderSessionEntity(@NotNull final UUID id,
                                 @NotNull final UUID providerId,
                                 @NotNull final UUID userId,
                                 @NotNull final String subject,
                                 @Nullable final String sid,
                                 @NotNull final Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.sid = sid;
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    /**
     * Returns the row id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the account that signed in.
     *
     * @return the account id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns the provider's id of the person.
     *
     * @return the subject
     */
    @NotNull
    public String subject() {
        return Objects.requireNonNull(this.subject, "subject");
    }
}
