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

import de.splatgames.parison.server.identity.account.service.signin.LinkPurpose;
import de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A stored one-time link: the table {@code account_link}.
 *
 * <p>Only the SHA-256 hash of the link's token is stored, so the database alone opens no account. A link is
 * <em>open</em> until it is used, canceled or expires; {@link OneTimeLinks} is the only code that changes it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AccountLinkRepository
 */
@Entity
@Table(name = "account_link")
public class AccountLinkEntity {

    /**
     * The link id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The account the link leads into.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * What the link is for.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 16)
    @Nullable
    private LinkPurpose purpose;

    /**
     * The SHA-256 hash of the token as 64 lower-case hex digits.
     */
    @Column(name = "token_hash", nullable = false, length = 64)
    @Nullable
    private String tokenHash;

    /**
     * Who created the link, or {@code null} for the host or a deleted account.
     */
    @Column(name = "created_by")
    @Nullable
    private UUID createdBy;

    /**
     * Through what the link was created: the name of a {@code SecurityEventVia}.
     */
    @Column(name = "created_via", nullable = false, length = 16)
    @Nullable
    private String createdVia;

    /**
     * When the link was created.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * When the link expires.
     */
    @Column(name = "expires_at", nullable = false)
    @Nullable
    private Instant expiresAt;

    /**
     * When the link was used, or {@code null}.
     */
    @Column(name = "used_at")
    @Nullable
    private Instant usedAt;

    /**
     * When the link was canceled, or {@code null}.
     */
    @Column(name = "canceled_at")
    @Nullable
    private Instant canceledAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected AccountLinkEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates an open link.
     *
     * @param id         the link id
     * @param userId     the account it leads into
     * @param purpose    what it is for
     * @param tokenHash  the SHA-256 hash of the token
     * @param createdBy  who created it, or {@code null} on the host
     * @param createdVia through what it was created
     * @param createdAt  when it was created
     * @param expiresAt  when it expires
     * @throws NullPointerException if an argument other than {@code createdBy} is {@code null}
     */
    public AccountLinkEntity(@NotNull final UUID id,
                             @NotNull final UUID userId,
                             @NotNull final LinkPurpose purpose,
                             @NotNull final String tokenHash,
                             @Nullable final UUID createdBy,
                             @NotNull final String createdVia,
                             @NotNull final Instant createdAt,
                             @NotNull final Instant expiresAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.purpose = Objects.requireNonNull(purpose, "purpose");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash");
        this.createdBy = createdBy;
        this.createdVia = Objects.requireNonNull(createdVia, "createdVia");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    }

    /**
     * Returns the link id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the account the link leads into.
     *
     * @return the account id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns what the link is for.
     *
     * @return the purpose
     */
    @NotNull
    public LinkPurpose purpose() {
        return Objects.requireNonNull(this.purpose, "purpose");
    }

    /**
     * Returns the hash of the token.
     *
     * @return 64 hex digits
     */
    @NotNull
    public String tokenHash() {
        return Objects.requireNonNull(this.tokenHash, "tokenHash");
    }

    /**
     * Returns who created the link.
     *
     * @return the account id, or {@code null} for the host or a deleted account
     */
    @Nullable
    public UUID createdBy() {
        return this.createdBy;
    }

    /**
     * Returns through what the link was created.
     *
     * @return the name of the way
     */
    @NotNull
    public String createdVia() {
        return Objects.requireNonNull(this.createdVia, "createdVia");
    }

    /**
     * Returns when the link was created.
     *
     * @return the time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns when the link expires.
     *
     * @return the time
     */
    @NotNull
    public Instant expiresAt() {
        return Objects.requireNonNull(this.expiresAt, "expiresAt");
    }

    /**
     * Returns when the link was used.
     *
     * @return the time, or {@code null} if it was not used
     */
    @Nullable
    public Instant usedAt() {
        return this.usedAt;
    }

    /**
     * Returns when the link was canceled.
     *
     * @return the time, or {@code null} if it was not canceled
     */
    @Nullable
    public Instant canceledAt() {
        return this.canceledAt;
    }

    /**
     * Tells whether the link still works at a time.
     *
     * @param now the time
     * @return {@code true} if it was neither used nor canceled and has not expired
     */
    public boolean open(@NotNull final Instant now) {
        return this.usedAt == null && this.canceledAt == null && now.isBefore(this.expiresAt());
    }

    /**
     * Marks the link used.
     *
     * @param when when it was used
     */
    public void use(@NotNull final Instant when) {
        this.usedAt = Objects.requireNonNull(when, "when");
    }

    /**
     * Marks the link canceled.
     *
     * @param when when it was canceled
     */
    public void cancel(@NotNull final Instant when) {
        this.canceledAt = Objects.requireNonNull(when, "when");
    }
}
