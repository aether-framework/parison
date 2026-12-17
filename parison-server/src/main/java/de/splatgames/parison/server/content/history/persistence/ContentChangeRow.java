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

package de.splatgames.parison.server.content.history.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.ContentPaths;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One row of the content history: one leaf property of one document, changed by one save or by a run of saves of
 * one author that were merged. An author is a person together with the agent that acted for them, if any: a
 * person's saves and their agent's saves are never merged into one row, nor two tool calls of one agent.
 *
 * <h2>Values</h2>
 * Each side, old and new, is stored in one of three states:
 * <ul>
 *   <li>absent: value and size are {@code null}; the property did not exist before, or no longer exists after;</li>
 *   <li>kept: the value is the compact JSON text, the size {@code null};</li>
 *   <li>omitted: the value is {@code null} and the size is the length of its JSON text in UTF-8 bytes, because it was
 *       too large to keep.</li>
 * </ul>
 *
 * @param id          the row id, a UUID version 7, so ids of rows created later are greater
 * @param projectId   the document's project
 * @param documentId  the document
 * @param revision    the document's version after the latest save the row covers
 * @param dataVersion the data version the values are in
 * @param path        the leaf's normalized path, see {@link ContentPaths}
 * @param oldValue    the JSON text before, or {@code null} if absent or omitted
 * @param oldSize     the UTF-8 length of an omitted old value, or {@code null}
 * @param newValue    the JSON text after, or {@code null} if absent or omitted
 * @param newSize     the UTF-8 length of an omitted new value, or {@code null}
 * @param userId      the person who made the change, or {@code null} after the account was deleted
 * @param changedAt   when the latest save the row covers happened
 * @param kind        why the property changed
 * @param attribution the agent that made the change for the person; {@link Attribution#NONE} when the person made it
 *                    themselves
 * @param suggestionId the accepted suggestion the change wrote, or {@code null} for a change written directly; rows
 *                     of two suggestions, or of a suggestion and a direct write, are never merged
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContentChangeStore
 */
public record ContentChangeRow(@NotNull UUID id,
                               @NotNull UUID projectId,
                               @NotNull UUID documentId,
                               long revision,
                               int dataVersion,
                               @NotNull String path,
                               @Nullable String oldValue,
                               @Nullable Integer oldSize,
                               @Nullable String newValue,
                               @Nullable Integer newSize,
                               @Nullable UUID userId,
                               @NotNull Instant changedAt,
                               @NotNull ContentChangeKind kind,
                               @NotNull Attribution attribution,
                               @Nullable UUID suggestionId) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component that must not be {@code null} is
     * @throws IllegalArgumentException if a side has both a value and a size
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ContentChangeRow {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(changedAt, "changedAt");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(attribution, "attribution");
        if ((oldValue != null && oldSize != null) || (newValue != null && newSize != null)) {
            throw new IllegalArgumentException("A side of a content change is either kept or omitted, not both");
        }
    }

    /**
     * Creates a row written directly, not by accepting a suggestion.
     *
     * @param id          the row id
     * @param projectId   the document's project
     * @param documentId  the document
     * @param revision    the document's version after the latest save the row covers
     * @param dataVersion the data version the values are in
     * @param path        the leaf's normalized path
     * @param oldValue    the JSON text before, or {@code null} if absent or omitted
     * @param oldSize     the UTF-8 length of an omitted old value, or {@code null}
     * @param newValue    the JSON text after, or {@code null} if absent or omitted
     * @param newSize     the UTF-8 length of an omitted new value, or {@code null}
     * @param userId      the person who made the change, or {@code null} after the account was deleted
     * @param changedAt   when the latest save the row covers happened
     * @param kind        why the property changed
     * @param attribution the agent that made the change for the person, or {@link Attribution#NONE}
     * @throws NullPointerException     if a component that must not be {@code null} is
     * @throws IllegalArgumentException if a side has both a value and a size
     */
    public ContentChangeRow(@NotNull final UUID id,
                            @NotNull final UUID projectId,
                            @NotNull final UUID documentId,
                            final long revision,
                            final int dataVersion,
                            @NotNull final String path,
                            @Nullable final String oldValue,
                            @Nullable final Integer oldSize,
                            @Nullable final String newValue,
                            @Nullable final Integer newSize,
                            @Nullable final UUID userId,
                            @NotNull final Instant changedAt,
                            @NotNull final ContentChangeKind kind,
                            @NotNull final Attribution attribution) {
        this(id, projectId, documentId, revision, dataVersion, path, oldValue, oldSize, newValue, newSize, userId,
                changedAt, kind, attribution, null);
    }

    /**
     * Creates a row a person made themselves.
     *
     * @param id          the row id
     * @param projectId   the document's project
     * @param documentId  the document
     * @param revision    the document's version after the latest save the row covers
     * @param dataVersion the data version the values are in
     * @param path        the leaf's normalized path
     * @param oldValue    the JSON text before, or {@code null} if absent or omitted
     * @param oldSize     the UTF-8 length of an omitted old value, or {@code null}
     * @param newValue    the JSON text after, or {@code null} if absent or omitted
     * @param newSize     the UTF-8 length of an omitted new value, or {@code null}
     * @param userId      the person who made the change, or {@code null} after the account was deleted
     * @param changedAt   when the latest save the row covers happened
     * @param kind        why the property changed
     * @throws NullPointerException     if a component that must not be {@code null} is
     * @throws IllegalArgumentException if a side has both a value and a size
     */
    public ContentChangeRow(@NotNull final UUID id,
                            @NotNull final UUID projectId,
                            @NotNull final UUID documentId,
                            final long revision,
                            final int dataVersion,
                            @NotNull final String path,
                            @Nullable final String oldValue,
                            @Nullable final Integer oldSize,
                            @Nullable final String newValue,
                            @Nullable final Integer newSize,
                            @Nullable final UUID userId,
                            @NotNull final Instant changedAt,
                            @NotNull final ContentChangeKind kind) {
        this(id, projectId, documentId, revision, dataVersion, path, oldValue, oldSize, newValue, newSize, userId,
                changedAt, kind, Attribution.NONE, null);
    }

    /**
     * Returns when the first save a row covers was stored. A row that later saves continued keeps its id, which holds
     * the time it was created, while its time moves on.
     *
     * @param id        the row's id, from {@link OrderedIds}
     * @param changedAt the time of the latest save the row covers
     * @return the time of the first one, at most a moment after it for a continued row and never after
     *         {@code changedAt}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Instant startedAt(@NotNull final UUID id, @NotNull final Instant changedAt) {
        Objects.requireNonNull(changedAt, "changedAt");
        final Instant created = OrderedIds.createdAt(id);
        return created.isBefore(changedAt) ? created : changedAt;
    }
}
