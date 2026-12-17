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

package de.splatgames.parison.story.api.point;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.internal.Checks;
import de.splatgames.parison.story.api.internal.KeepingCodec;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A story point, the content of a {@code core.story:point} document: one thing that happens.
 *
 * <h2>Order</h2>
 * Points are ordered by {@code rank}, compared character by character by code ({@link String#compareTo}), and by
 * document id where two ranks are equal. A rank consists of digits and ASCII letters and does not end in {@code 0},
 * so another one always fits before, between and after. Moving a point changes only its own rank, so two people who
 * move different points never undo each other's move.
 *
 * <p>A text has at most 100,000 characters, a key or an id at most 128 and a list at most 10,000 elements; a value
 * past a limit is refused, never shortened.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param title   the title people read; may be empty
 * @param summary what happens, in the author's words; may be empty
 * @param slotId  the id of the slot in the story's head the point stands in, or empty for a loose point; the slot may
 *                be gone
 * @param rank    the place among the points, see {@link #MAX_RANK_LENGTH}
 * @param threads the threads the point belongs to; distinct ids
 * @param people  the characters who take part; distinct ids
 * @param flags   the flags it sets or needs; distinct ids
 * @param state   how settled it is
 * @param notes   the notes, in the order they are shown; distinct ids
 * @param serves  the documents that bring it into the game; distinct ids
 * @param kept    the stored fields this version does not know, {@link KeptFields#NONE} for a new value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PointContent(@NotNull String title,
                           @NotNull String summary,
                           @NotNull String slotId,
                           @NotNull String rank,
                           @NotNull @Unmodifiable List<PointThread> threads,
                           @NotNull @Unmodifiable List<PointPerson> people,
                           @NotNull @Unmodifiable List<FlagUse> flags,
                           @NotNull Agreement state,
                           @NotNull @Unmodifiable List<Note> notes,
                           @NotNull @Unmodifiable List<PointTarget> serves,
                           @NotNull KeptFields kept) {

    /**
     * The most characters of a rank.
     */
    public static final int MAX_RANK_LENGTH = 4096;

    /**
     * The rank of a point that was not moved yet.
     */
    public static final String FIRST_RANK = "V";

    /**
     * A point nobody has written anything about yet.
     */
    @NotNull
    public static final PointContent EMPTY = new PointContent("", "", "", FIRST_RANK, List.of(), List.of(),
            List.of(), Agreement.IDEA, List.of(), List.of(), KeptFields.NONE);

    /**
     * Reads and writes the components by name and keeps unknown fields beside them.
     */
    @NotNull
    public static final Codec<PointContent> CODEC = KeepingCodec.derive(PointContent.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a component breaks the rules the type names
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PointContent {
        Checks.text(title, "title");
        Checks.text(summary, "summary");
        Checks.optionalKey(slotId, "slot id");
        checkRank(rank);
        threads = List.copyOf(threads);
        Checks.elements(threads, PointThread::id, "threads");
        people = List.copyOf(people);
        Checks.elements(people, PointPerson::id, "people");
        flags = List.copyOf(flags);
        Checks.elements(flags, FlagUse::id, "flags");
        Objects.requireNonNull(state, "state");
        notes = List.copyOf(notes);
        Checks.elements(notes, Note::id, "notes");
        serves = List.copyOf(serves);
        Checks.elements(serves, PointTarget::id, "served documents");
        Objects.requireNonNull(kept, "kept");
    }

    /**
     * Checks a rank.
     *
     * @param rank the rank
     * @throws NullPointerException     if {@code rank} is {@code null}
     * @throws IllegalArgumentException if it is empty, longer than {@value #MAX_RANK_LENGTH} characters, ends in
     *                                  {@code 0} or has a character that is no digit and no ASCII letter
     */
    private static void checkRank(@NotNull final String rank) {
        Objects.requireNonNull(rank, "rank");
        if (rank.isEmpty() || rank.length() > MAX_RANK_LENGTH || rank.endsWith("0")
                || !rank.chars().allMatch(PointContent::isRankCharacter)) {
            throw new IllegalArgumentException("A rank has 1 to " + MAX_RANK_LENGTH
                    + " digits and ASCII letters and does not end in 0");
        }
    }

    /**
     * Tells whether a character may be in a rank.
     *
     * @param character the character
     * @return {@code true} for a digit or an ASCII letter
     */
    private static boolean isRankCharacter(final int character) {
        return (character >= '0' && character <= '9') || (character >= 'A' && character <= 'Z')
                || (character >= 'a' && character <= 'z');
    }
}
