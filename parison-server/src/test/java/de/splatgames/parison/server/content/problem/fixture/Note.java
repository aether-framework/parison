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

package de.splatgames.parison.server.content.problem.fixture;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A note: the shelves and the items it refers to.
 *
 * @param documents the shelves it refers to
 * @param items     the items it refers to
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Note(@NotNull List<DocumentRef> documents, @NotNull List<ItemRef> items) {

    /**
     * The codec of a note.
     */
    public static final Codec<Note> CODEC = RecordCodecs.derive(Note.class);

    /**
     * Copies the lists.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Note {
        documents = List.copyOf(Objects.requireNonNull(documents, "documents"));
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    /**
     * Returns a note that refers to nothing.
     *
     * @return the note
     */
    @NotNull
    public static Note empty() {
        return new Note(List.of(), List.of());
    }
}
