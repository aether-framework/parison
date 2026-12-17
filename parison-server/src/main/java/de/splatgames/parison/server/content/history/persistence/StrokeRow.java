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
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One row of the stroke journal: a stroke of a live edit with the slices it had so far.
 *
 * @param id         the row id
 * @param projectId  the project of the document
 * @param documentId the document
 * @param stroke     the client's stroke id, shared by the stroke's slices
 * @param userId     who made the stroke, or {@code null} for a deleted account
 * @param kind       what the stroke did: {@code paint}, {@code fill}, {@code clear}, {@code create},
 *                   {@code update}, {@code move} or {@code delete}
 * @param target     the part kind and layer, as {@code tiles/ground}
 * @param count      the cells written or objects changed, summed over the slices
 * @param minX       the leftmost column or unit touched
 * @param minY       the top row or unit touched
 * @param maxX       the rightmost column or unit touched
 * @param maxY       the bottom row or unit touched
 * @param revision   the document version after the stroke's latest slice
 * @param firstRevision the document version after the stroke's first slice, or 0 for a stroke journaled before it
 *                   was recorded
 * @param startedAt  when the first slice was applied
 * @param changedAt  when the latest slice was applied
 * @param attribution the agent that made the stroke for the person, or {@link Attribution#NONE}; a person's stroke
 *                   and their agent's are never one row
 * @param suggestionId the accepted suggestion the stroke wrote, or {@code null} for a stroke written directly
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StrokeRow(@NotNull UUID id,
                        @NotNull UUID projectId,
                        @NotNull UUID documentId,
                        @NotNull String stroke,
                        @Nullable UUID userId,
                        @NotNull String kind,
                        @NotNull String target,
                        int count,
                        long minX,
                        long minY,
                        long maxX,
                        long maxY,
                        long revision,
                        long firstRevision,
                        @NotNull Instant startedAt,
                        @NotNull Instant changedAt,
                        @NotNull Attribution attribution,
                        @Nullable UUID suggestionId) {

    /**
     * Checks that no required component is missing.
     *
     * @throws NullPointerException if a component other than {@code userId} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StrokeRow {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(stroke, "stroke");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(changedAt, "changedAt");
        Objects.requireNonNull(attribution, "attribution");
    }
}
