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
 * One tie of a character as it reads from that character's side: either a relation the character states itself, or
 * one another character states about it, read back with the kind's inverse.
 *
 * <p>If Mira states "Tom is my parent", Mira's tie reads {@code (Tom, parent, stated)} and Tom's reads
 * {@code (Mira, child, not stated)}. {@link Relations#of} gives every tie of a character.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param other    the other character
 * @param kind     the key of what the other character is to this one, from this one's side
 * @param relation the id of the stored relation the tie comes from
 * @param holder   the character that stores the relation: this one if {@code stated}, else {@code other}
 * @param stated   whether this character stores the relation itself; a tie that is not stated is changed on the
 *                 other character
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Tie(@NotNull CharacterRef other, @NotNull String kind, @NotNull String relation,
                  @NotNull CharacterRef holder, boolean stated) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the kind is not a key or the relation id not a stable id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Tie {
        Objects.requireNonNull(other, "other");
        Checks.key(kind, "a relation kind");
        Checks.stableId(relation, "A relation");
        Objects.requireNonNull(holder, "holder");
    }
}
