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

package de.splatgames.parison.npc.api.export;

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * One relation of an exported character, read from its side.
 *
 * <p>A relation is stored once, on one of the two characters. The export lists it on both: on the character that
 * states it with its kind ({@link #stated()} is {@code true}), and on the other with the kind's inverse
 * ({@link #stated()} is {@code false}). If Mira states "Tom is my parent", Mira's export lists
 * {@code (Tom, parent, stated)} and Tom's lists {@code (Mira, child, not stated)}; both carry the same
 * {@link #relation()} id and note.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param other    the other character, by id with its export key and name
 * @param kind     the key of what the other character is to this one
 * @param kindName the cast's name for the kind, or empty if the cast does not offer the kind
 * @param relation the stable id of the stored relation
 * @param stated   whether this character stores the relation itself
 * @param note     the note on the relation, possibly empty
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedRelation(@NotNull ExportedRef other,
                               @NotNull String kind,
                               @NotNull Optional<String> kindName,
                               @NotNull String relation,
                               boolean stated,
                               @NotNull String note) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedRelation {
        Objects.requireNonNull(other, "other");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(kindName, "kindName");
        Objects.requireNonNull(relation, "relation");
        Objects.requireNonNull(note, "note");
    }
}
