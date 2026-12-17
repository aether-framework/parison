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

package de.splatgames.parison.server.workspace.activity.persistence;

import de.splatgames.parison.server.workspace.activity.service.RecentDocumentTouches;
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
 * When a user last opened or changed a document: the table {@code recent_document}.
 *
 * <p>There is one row per user and document, moved forward in place by every later touch. Rows go with their
 * document and with their user.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RecentDocumentTouches
 */
@Entity
@Table(name = "recent_document")
public class RecentDocumentEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The user.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The document.
     */
    @Column(name = "document_id", nullable = false)
    @Nullable
    private UUID documentId;

    /**
     * When the user last opened or changed the document.
     */
    @Column(name = "touched_at", nullable = false)
    @Nullable
    private Instant touchedAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected RecentDocumentEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Records the first touch of a document by a user.
     *
     * @param id         the row id
     * @param userId     the user
     * @param documentId the document
     * @param touchedAt  when the user opened or changed the document
     * @throws NullPointerException if an argument is {@code null}
     */
    public RecentDocumentEntity(@NotNull final UUID id,
                                @NotNull final UUID userId,
                                @NotNull final UUID documentId,
                                @NotNull final Instant touchedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.documentId = Objects.requireNonNull(documentId, "documentId");
        this.touchedAt = Objects.requireNonNull(touchedAt, "touchedAt");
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
     * Returns the user.
     *
     * @return the user id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns the document.
     *
     * @return the document id
     */
    @NotNull
    public UUID documentId() {
        return Objects.requireNonNull(this.documentId, "documentId");
    }

    /**
     * Returns when the user last opened or changed the document.
     *
     * @return the time of the last touch
     */
    @NotNull
    public Instant touchedAt() {
        return Objects.requireNonNull(this.touchedAt, "touchedAt");
    }

    /**
     * Records a later touch; an earlier time, from a request that finished late, is ignored.
     *
     * @param at when the user opened or changed the document
     */
    public void touch(@NotNull final Instant at) {
        if (this.touchedAt == null || at.isAfter(this.touchedAt)) {
            this.touchedAt = at;
        }
    }
}
