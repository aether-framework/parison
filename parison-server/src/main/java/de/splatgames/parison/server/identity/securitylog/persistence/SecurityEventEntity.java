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

package de.splatgames.parison.server.identity.securitylog.persistence;

import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.identity.securitylog.service.SecurityLogPruner;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One entry of the security log: the table {@code security_event}.
 *
 * <p>Entries are append-only: the entity has no mutators and Hibernate treats it as immutable, so an entry is never
 * changed once written. The database numbers entries in the order they are written; that number orders the log and
 * is the cursor of its pages. Accounts are named by id and by the username they had then, without a foreign key, so
 * an entry outlives its account. {@link SecurityEvents} is the only code that writes entries, and the retention run of
 * {@link SecurityLogPruner} the only code that deletes them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SecurityEventRepository
 */
@Entity
@Immutable
@Table(name = "security_event")
public class SecurityEventEntity {

    /**
     * The entry number, assigned by the database in the order entries are written.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Nullable
    private Long id;

    /**
     * When it happened.
     */
    @Column(name = "occurred_at", nullable = false, updatable = false)
    @Nullable
    private Instant occurredAt;

    /**
     * What happened: the name of a {@code SecurityEventKind}.
     */
    @Column(name = "kind", nullable = false, length = 48, updatable = false)
    @Nullable
    private String kind;

    /**
     * Through what it happened: the name of a {@code SecurityEventVia}.
     */
    @Column(name = "via", nullable = false, length = 16, updatable = false)
    @Nullable
    private String via;

    /**
     * The account that acted, or {@code null} if nobody signed in acted.
     */
    @Column(name = "actor_id", updatable = false)
    @Nullable
    private UUID actorId;

    /**
     * The username the acting account had then, or {@code null}.
     */
    @Column(name = "actor_username", length = 32, updatable = false)
    @Nullable
    private String actorUsername;

    /**
     * The account it happened to, or {@code null} if it concerns no account.
     */
    @Column(name = "subject_id", updatable = false)
    @Nullable
    private UUID subjectId;

    /**
     * The username that account had then, or {@code null}.
     */
    @Column(name = "subject_username", length = 32, updatable = false)
    @Nullable
    private String subjectUsername;

    /**
     * The network address of the request, or {@code null} without one.
     */
    @Column(name = "address", length = 64, updatable = false)
    @Nullable
    private String address;

    /**
     * The user agent of the request, cut to 256 characters, or {@code null}.
     */
    @Column(name = "user_agent", length = 256, updatable = false)
    @Nullable
    private String userAgent;

    /**
     * The details as a compact JSON object of short texts.
     */
    @Column(name = "details", nullable = false, updatable = false)
    @Nullable
    private String details;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected SecurityEventEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates an entry.
     *
     * @param occurredAt      when it happened
     * @param kind            what happened
     * @param via             through what it happened
     * @param actorId         the acting account, or {@code null}
     * @param actorUsername   its username then, or {@code null}
     * @param subjectId       the account it happened to, or {@code null}
     * @param subjectUsername its username then, or {@code null}
     * @param address         the network address, or {@code null}
     * @param userAgent       the user agent, at most 256 characters, or {@code null}
     * @param details         the details as a compact JSON object
     * @throws NullPointerException if {@code occurredAt}, {@code kind}, {@code via} or {@code details} is
     *                              {@code null}
     */
    public SecurityEventEntity(@NotNull final Instant occurredAt,
                               @NotNull final String kind,
                               @NotNull final String via,
                               @Nullable final UUID actorId,
                               @Nullable final String actorUsername,
                               @Nullable final UUID subjectId,
                               @Nullable final String subjectUsername,
                               @Nullable final String address,
                               @Nullable final String userAgent,
                               @NotNull final String details) {
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.via = Objects.requireNonNull(via, "via");
        this.actorId = actorId;
        this.actorUsername = actorUsername;
        this.subjectId = subjectId;
        this.subjectUsername = subjectUsername;
        this.address = address;
        this.userAgent = userAgent;
        this.details = Objects.requireNonNull(details, "details");
    }

    /**
     * Returns the entry number.
     *
     * @return the number, higher for later entries
     * @throws NullPointerException if the entry is not stored yet
     */
    public long id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns when it happened.
     *
     * @return the time
     */
    @NotNull
    public Instant occurredAt() {
        return Objects.requireNonNull(this.occurredAt, "occurredAt");
    }

    /**
     * Returns what happened.
     *
     * @return the kind's name
     */
    @NotNull
    public String kind() {
        return Objects.requireNonNull(this.kind, "kind");
    }

    /**
     * Returns through what it happened.
     *
     * @return the name of the way
     */
    @NotNull
    public String via() {
        return Objects.requireNonNull(this.via, "via");
    }

    /**
     * Returns the acting account.
     *
     * @return its id, or {@code null}
     */
    @Nullable
    public UUID actorId() {
        return this.actorId;
    }

    /**
     * Returns the username the acting account had then.
     *
     * @return the username, or {@code null}
     */
    @Nullable
    public String actorUsername() {
        return this.actorUsername;
    }

    /**
     * Returns the account it happened to.
     *
     * @return its id, or {@code null}
     */
    @Nullable
    public UUID subjectId() {
        return this.subjectId;
    }

    /**
     * Returns the username that account had then.
     *
     * @return the username, or {@code null}
     */
    @Nullable
    public String subjectUsername() {
        return this.subjectUsername;
    }

    /**
     * Returns the network address of the request.
     *
     * @return the address, or {@code null}
     */
    @Nullable
    public String address() {
        return this.address;
    }

    /**
     * Returns the user agent of the request.
     *
     * @return the user agent, or {@code null}
     */
    @Nullable
    public String userAgent() {
        return this.userAgent;
    }

    /**
     * Returns the details.
     *
     * @return a compact JSON object of short texts
     */
    @NotNull
    public String details() {
        return Objects.requireNonNull(this.details, "details");
    }
}
