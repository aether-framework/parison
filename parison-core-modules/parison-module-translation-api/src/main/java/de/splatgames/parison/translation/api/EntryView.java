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

package de.splatgames.parison.translation.api;

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What Translation shows another module of one entry of a translation table: its stable id, its key and its speaker,
 * as typed and as a document.
 *
 * <p>The view holds the least a contribution needs to relate the entry to data of its own, not the entry's texts, so
 * Translation can change how it stores tables without breaking contributors. A module that keeps data about entries
 * stores it in its own documents, keyed by {@link #id()}, which never changes while the entry exists, or by
 * {@link #key()}, which the game uses and people may rename.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id         the stable id of the entry, unique in its table
 * @param key        the key of the entry, for example {@code quest.greeting}
 * @param speaker    who speaks the entry's text as typed, for example {@code Bram}; empty for a text nobody speaks
 * @param speakerRef the document that speaks the entry's text, such as a character, or empty when none was picked
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportColumn
 */
public record EntryView(@NotNull String id,
                        @NotNull String key,
                        @NotNull Optional<String> speaker,
                        @NotNull Optional<SpeakerRef> speakerRef) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EntryView {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(speaker, "speaker");
        Objects.requireNonNull(speakerRef, "speakerRef");
    }

    /**
     * Creates a view of an entry without a speaker document.
     *
     * @param id      the stable id of the entry, unique in its table
     * @param key     the key of the entry
     * @param speaker who speaks the entry's text as typed, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    public EntryView(@NotNull final String id, @NotNull final String key, @NotNull final Optional<String> speaker) {
        this(id, key, speaker, Optional.empty());
    }
}
