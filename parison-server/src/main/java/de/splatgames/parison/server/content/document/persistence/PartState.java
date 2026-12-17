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

package de.splatgames.parison.server.content.document.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One stored state of a part or of the head of a document stored in parts: what a save wrote.
 *
 * <p>The states of a part, read in time order, say what the part held at any time since the oldest kept one, which
 * is how a part or a whole document is restored as it was. A part that did not change shares its state with every
 * later time: nothing is copied for it.
 *
 * @param id          the row id
 * @param key         the part's key, or {@link #HEAD} for the head
 * @param revision    the version of the save that wrote it
 * @param dataVersion the data version of the content
 * @param content     the content as compact JSON, or {@code null} where the save removed the part
 * @param userId      the person who saved, or {@code null} once the account is deleted
 * @param changedAt   the time of the save
 * @param kind        the label of the kind of change, as the content history writes it
 * @param attribution the agent that saved for the person, or {@link Attribution#NONE}; a state to store that names
 *                    none is stored with the agent acting for its person at that time
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PartState(@NotNull UUID id,
                        @NotNull String key,
                        long revision,
                        int dataVersion,
                        @Nullable String content,
                        @Nullable UUID userId,
                        @NotNull Instant changedAt,
                        @NotNull String kind,
                        @NotNull Attribution attribution) {

    /**
     * The key under which the head's states are stored; no part key can have it, since a key starts with a letter.
     */
    public static final String HEAD = "@head";

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component other than {@code content} and {@code userId} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PartState {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(changedAt, "changedAt");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(attribution, "attribution");
    }

    /**
     * Creates a state that names no agent.
     *
     * @param id          the row id
     * @param key         the part's key, or {@link #HEAD} for the head
     * @param revision    the version of the save that wrote it
     * @param dataVersion the data version of the content
     * @param content     the content as compact JSON, or {@code null} where the save removed the part
     * @param userId      the person who saved, or {@code null} once the account is deleted
     * @param changedAt   the time of the save
     * @param kind        the label of the kind of change, as the content history writes it
     * @throws NullPointerException if a component other than {@code content} and {@code userId} is {@code null}
     */
    public PartState(@NotNull final UUID id,
                     @NotNull final String key,
                     final long revision,
                     final int dataVersion,
                     @Nullable final String content,
                     @Nullable final UUID userId,
                     @NotNull final Instant changedAt,
                     @NotNull final String kind) {
        this(id, key, revision, dataVersion, content, userId, changedAt, kind, Attribution.NONE);
    }
}
