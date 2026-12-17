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

package de.splatgames.parison.cutscene.api.step;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How long a kind of step takes.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StepLength {

    /**
     * The kind.
     */
    @NotNull
    private final Kind kind;

    /**
     * The milliseconds of {@link Kind#MILLIS}, otherwise 0.
     */
    private final int millis;

    /**
     * The fields the length comes from.
     */
    @NotNull
    @Unmodifiable
    private final List<String> fields;

    /**
     * The text the player reads, or {@code null}.
     */
    @Nullable
    private final String slot;

    /**
     * Creates a length.
     *
     * @param kind   the kind
     * @param millis the milliseconds
     * @param fields the fields the length comes from
     * @param slot   the text the player reads, or {@code null}
     */
    private StepLength(@NotNull final Kind kind, final int millis, @NotNull final List<String> fields,
                       @Nullable final String slot) {
        this.kind = kind;
        this.millis = millis;
        this.fields = fields;
        this.slot = slot;
    }

    /**
     * Returns the length of a step that takes no time.
     *
     * @return the length
     */
    @NotNull
    @Contract("-> new")
    public static StepLength instant() {
        return new StepLength(Kind.INSTANT, 0, List.of(), null);
    }

    /**
     * Returns a fixed length.
     *
     * @param millis milliseconds, 0 or more
     * @return the length
     * @throws IllegalArgumentException if {@code millis} is negative
     */
    @NotNull
    @Contract("_ -> new")
    public static StepLength millis(final int millis) {
        if (millis < 0) {
            throw new IllegalArgumentException("A length is 0 or more milliseconds, not " + millis);
        }
        return new StepLength(Kind.MILLIS, millis, List.of(), null);
    }

    /**
     * Returns the length that a field of the step holds.
     *
     * @param field the id of the field, whole milliseconds
     * @return the length
     * @throws NullPointerException if {@code field} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static StepLength field(@NotNull final String field) {
        return new StepLength(Kind.FIELD, 0, List.of(Objects.requireNonNull(field, "field")), null);
    }

    /**
     * Returns the length of a walk, which Parison measures on the map.
     *
     * @param who  the id of the field with the cast member
     * @param to   the id of the field with the spot
     * @param pace the id of the field with the pace in pixels per second
     * @return the length
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static StepLength way(@NotNull final String who, @NotNull final String to, @NotNull final String pace) {
        return new StepLength(Kind.WAY, 0, List.of(Objects.requireNonNull(who, "who"),
                Objects.requireNonNull(to, "to"), Objects.requireNonNull(pace, "pace")), null);
    }

    /**
     * Returns the length of a step that waits for the player without a text that says how long that may take, such as
     * a choice, whose preview stands still until somebody answers.
     *
     * @return the length
     */
    @NotNull
    @Contract("-> new")
    public static StepLength untilPlayer() {
        return new StepLength(Kind.UNTIL_PLAYER, 0, List.of(), null);
    }

    /**
     * Returns the length of a step that waits for the player.
     *
     * @param slot the name of the text they read meanwhile, from which the preview guesses a length
     * @return the length
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static StepLength untilPlayer(@NotNull final String slot) {
        return new StepLength(Kind.UNTIL_PLAYER, 0, List.of(), Objects.requireNonNull(slot, "slot"));
    }

    /**
     * Returns the length nobody knows before the game runs.
     *
     * @return the length
     */
    @NotNull
    @Contract("-> new")
    public static StepLength unknown() {
        return new StepLength(Kind.UNKNOWN, 0, List.of(), null);
    }

    /**
     * Returns the kind.
     *
     * @return the kind
     */
    @NotNull
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the milliseconds where they are fixed.
     *
     * @return the length for {@link Kind#MILLIS}, 0 for {@link Kind#INSTANT}, empty for the others
     */
    @NotNull
    public OptionalInt millis() {
        return this.kind == Kind.MILLIS || this.kind == Kind.INSTANT ? OptionalInt.of(this.millis)
                : OptionalInt.empty();
    }

    /**
     * Returns the fields the length comes from.
     *
     * @return the one field of {@link Kind#FIELD}; who, where to and the pace for {@link Kind#WAY}; otherwise empty
     */
    @NotNull
    @Unmodifiable
    public List<String> fields() {
        return this.fields;
    }

    /**
     * Returns the text the player reads.
     *
     * @return the name of the text for {@link Kind#UNTIL_PLAYER}, otherwise empty
     */
    @NotNull
    public Optional<String> slot() {
        return Optional.ofNullable(this.slot);
    }

    /**
     * Returns the kind and its values, for messages and logs.
     *
     * @return a short text
     */
    @NotNull
    @Override
    public String toString() {
        return switch (this.kind) {
            case MILLIS -> this.millis + " ms";
            case FIELD, WAY -> this.kind + " " + this.fields;
            case INSTANT, UNTIL_PLAYER, UNKNOWN -> this.kind.toString();
        };
    }

    /**
     * The kinds of length. More may come, so a {@code switch} over them needs a {@code default}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * No time at all.
         */
        INSTANT,

        /**
         * A fixed time.
         */
        MILLIS,

        /**
         * The time in a field of the step.
         */
        FIELD,

        /**
         * The time a walk takes.
         */
        WAY,

        /**
         * Until the player goes on.
         */
        UNTIL_PLAYER,

        /**
         * Nobody knows before the game runs.
         */
        UNKNOWN
    }
}
