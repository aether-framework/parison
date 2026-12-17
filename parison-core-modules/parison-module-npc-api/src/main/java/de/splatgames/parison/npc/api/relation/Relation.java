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

package de.splatgames.parison.npc.api.relation;

import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A tie from one character to another, such as "Tom is Mira's parent", stored once on the character that states it
 * (Mira).
 *
 * <p>The kind is the key of a {@link de.splatgames.parison.npc.api.cast.RelationType} of the project's cast. The other
 * character reads the tie from its side with the kind's inverse, so a tie is never stored twice; {@link Relations}
 * gives both sides. A kind the cast does not offer is kept as it is and reported, never dropped.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id    the relation's stable id
 * @param other the other character
 * @param kind  the key of the relation kind: what the other character is to this one; a lower-case letter followed
 *              by lower-case letters, digits and underscores
 * @param note  what people read about the tie; may be empty
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Relation(@NotNull String id, @NotNull CharacterRef other, @NotNull String kind,
                       @NotNull String note) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id or the kind not a key
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Relation {
        Checks.stableId(id, "A relation");
        Objects.requireNonNull(other, "other");
        Checks.key(kind, "a relation kind");
        Objects.requireNonNull(note, "note");
    }
}
