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

import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.cast.RelationType;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reads relations from both sides.
 *
 * <p>A relation is stored once, on the character that states it. The other character reads it back with the inverse
 * of its kind, which the cast names: if Mira states "Tom is my parent" and the cast's parent has the inverse child,
 * Tom reads "Mira is my child". A kind that reads the same both ways, such as friend, is its own inverse.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A character's ties are first the relations it states, in their stored order, then the relations others state
 *       about it, in the order of the map given and each one's stored order.</li>
 *   <li>A relation another character states is left out when this character already states one to that character
 *       with the same kind from its side, so a tie stored on both sides shows once. Two sides that disagree both
 *       show; the project's checks report them.</li>
 *   <li>The inverse of a kind the cast does not offer is the kind itself: nothing is dropped, and the checks report
 *       the kind.</li>
 *   <li>A relation of a character to itself shows once, as stated.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Relations {

    /**
     * Not instantiable: the class holds static rules only.
     */
    private Relations() {
    }

    /**
     * Returns every tie of a character, read from its side.
     *
     * @param character the character whose ties are read
     * @param stated    the relations each character stores, by character; the character itself may be among them
     * @param cast      the cast, which names the inverses
     * @return the ties, in the order of the class comment
     * @throws NullPointerException if an argument, a key or a value of {@code stated} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<Tie> of(@NotNull final CharacterRef character,
                               @NotNull final Map<CharacterRef, ? extends List<Relation>> stated,
                               @NotNull final CastContent cast) {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(stated, "stated");
        Objects.requireNonNull(cast, "cast");
        final List<Tie> ties = new ArrayList<>();
        final List<Relation> own = stated.containsKey(character) ? stated.get(character) : List.of();
        for (final Relation relation : own) {
            ties.add(new Tie(relation.other(), relation.kind(), relation.id(), character, true));
        }
        for (final Map.Entry<CharacterRef, ? extends List<Relation>> holder : stated.entrySet()) {
            if (holder.getKey().equals(character)) {
                continue;
            }
            for (final Relation relation : holder.getValue()) {
                if (!relation.other().equals(character)) {
                    continue;
                }
                final String kind = inverse(relation.kind(), cast);
                final boolean alreadyStated = own.stream().anyMatch(mine -> mine.other().equals(holder.getKey())
                        && mine.kind().equals(kind));
                if (!alreadyStated) {
                    ties.add(new Tie(holder.getKey(), kind, relation.id(), holder.getKey(), false));
                }
            }
        }
        return List.copyOf(ties);
    }

    /**
     * Returns the inverse of a relation kind: what the holder of a relation is to the other character.
     *
     * @param kind the key of the kind
     * @param cast the cast
     * @return the key of the inverse, or {@code kind} itself if the cast does not offer the kind
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String inverse(@NotNull final String kind, @NotNull final CastContent cast) {
        final RelationType type = Objects.requireNonNull(cast, "cast").relationType(Objects.requireNonNull(kind,
                "kind"));
        return type == null ? kind : type.inverse();
    }

    /**
     * Tells whether two relations, stored on two characters about each other, say the same.
     *
     * @param first  the relation the first character stores about the second
     * @param second the relation the second character stores about the first
     * @param cast   the cast
     * @return whether the second's kind is the inverse of the first's
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    public static boolean agree(@NotNull final Relation first, @NotNull final Relation second,
                                @NotNull final CastContent cast) {
        return inverse(Objects.requireNonNull(first, "first").kind(), cast)
                .equals(Objects.requireNonNull(second, "second").kind());
    }
}
