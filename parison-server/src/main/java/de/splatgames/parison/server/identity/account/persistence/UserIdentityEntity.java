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
 * An account of a sign-in provider connected to a Parison account: the table {@code user_identity}.
 *
 * <p>The provider account is named by the provider's issuer and its subject, which the provider never gives to
 * anybody else; an email address never names it. One provider account belongs to one Parison account, and a Parison
 * account connects at most one account of each provider.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UserIdentityRepository
 */
@Entity
@Table(name = "user_identity")
public class UserIdentityEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The Parison account.
     */
    @Column(name = "user_id", nullable = false, updatable = false)
    @Nullable
    private UUID userId;

    /**
     * The provider.
     */
    @Column(name = "provider_id", nullable = false, updatable = false)
    @Nullable
    private UUID providerId;

    /**
     * The issuer that vouches for the subject.
     */
    @Column(name = "issuer", nullable = false, length = 500, updatable = false)
    @Nullable
    private String issuer;

    /**
     * The provider's id of the person.
     */
    @Column(name = "subject", nullable = false, length = 255, updatable = false)
    @Nullable
    private String subject;

    /**
     * How the person is called at the provider, such as an address, shown to them; {@code null} if unknown.
     */
    @Column(name = "name", length = 254)
    @Nullable
    private String name;

    /**
     * When the accounts were connected.
     */
    @Column(name = "linked_at", nullable = false, updatable = false)
    @Nullable
    private Instant linkedAt;

    /**
     * When the person last signed in through it, or {@code null}.
     */
    @Column(name = "last_sign_in_at")
    @Nullable
    private Instant lastSignInAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected UserIdentityEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Connects a provider account to a Parison account.
     *
     * @param id         the row id
     * @param userId     the Parison account
     * @param providerId the provider
     * @param issuer     the issuer
     * @param subject    the provider's id of the person
     * @param name       how the person is called there, or {@code null}
     * @param now        the current time
     * @throws NullPointerException if a required argument is {@code null}
     */
    public UserIdentityEntity(@NotNull final UUID id,
                              @NotNull final UUID userId,
                              @NotNull final UUID providerId,
                              @NotNull final String issuer,
                              @NotNull final String subject,
                              @Nullable final String name,
                              @NotNull final Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.issuer = Objects.requireNonNull(issuer, "issuer");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.name = name;
        this.linkedAt = Objects.requireNonNull(now, "now");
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
     * Returns the Parison account.
     *
     * @return the account id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns the provider.
     *
     * @return the provider id
     */
    @NotNull
    public UUID providerId() {
        return Objects.requireNonNull(this.providerId, "providerId");
    }

    /**
     * Returns the issuer.
     *
     * @return the issuer
     */
    @NotNull
    public String issuer() {
        return Objects.requireNonNull(this.issuer, "issuer");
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

    /**
     * Returns how the person is called at the provider.
     *
     * @return the name, or {@code null}
     */
    @Nullable
    public String name() {
        return this.name;
    }

    /**
     * Returns when the accounts were connected.
     *
     * @return the time
     */
    @NotNull
    public Instant linkedAt() {
        return Objects.requireNonNull(this.linkedAt, "linkedAt");
    }

    /**
     * Returns when the person last signed in through it.
     *
     * @return the time, or {@code null}
     */
    @Nullable
    public Instant lastSignInAt() {
        return this.lastSignInAt;
    }

    /**
     * Records a sign-in through it.
     *
     * @param newName how the person is called there now, or {@code null} to keep the old name
     * @param at      when
     */
    public void signedIn(@Nullable final String newName, @NotNull final Instant at) {
        if (newName != null) {
            this.name = newName;
        }
        this.lastSignInAt = Objects.requireNonNull(at, "at");
    }
}
