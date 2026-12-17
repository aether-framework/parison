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

package de.splatgames.parison.npc.api;

import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.day.Presence;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Who is on a map at a moment, and whose position is not known.
 *
 * <p>An empty {@link #present()} alone never means that nobody is there: the map may be missing
 * ({@link #mapFound()}), and each character of {@link #unknown()} has no position that could be compared.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Whereabouts#on
 */
public final class Attendance {

    /**
     * Whether the map exists.
     */
    private final boolean mapFound;

    /**
     * The characters on the map.
     */
    @NotNull
    @Unmodifiable
    private final List<Presence> present;

    /**
     * The characters without a position, and why.
     */
    @NotNull
    @Unmodifiable
    private final Map<CharacterRef, Whereabout.Nowhere> unknown;

    /**
     * Creates the attendance of a builder.
     *
     * @param builder the builder
     */
    private Attendance(@NotNull final Builder builder) {
        this.mapFound = builder.mapFound;
        this.present = List.copyOf(builder.present);
        this.unknown = Collections.unmodifiableMap(new LinkedHashMap<>(builder.unknown));
    }

    /**
     * Starts an attendance of a map that exists, with nobody on it.
     *
     * @return the builder
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Tells whether the map was found. Without it nobody is present, whatever the schedules say.
     *
     * @return {@code false} if the map does not exist, cannot be read or is hidden from the person
     */
    public boolean mapFound() {
        return this.mapFound;
    }

    /**
     * Returns the characters on the map, walking or staying.
     *
     * @return the characters and their positions, in the order of the project's characters
     */
    @NotNull
    @Unmodifiable
    public List<Presence> present() {
        return this.present;
    }

    /**
     * Returns the project's characters that have no position at the moment, on this map or any other.
     *
     * <p>A character whose own document is damaged is not among them: the project does not list it.
     *
     * @return why each has none, in the order of the project's characters
     */
    @NotNull
    @Unmodifiable
    public Map<CharacterRef, Whereabout.Nowhere> unknown() {
        return this.unknown;
    }

    /**
     * Tells whether another object is an equal attendance.
     *
     * @param other the other object
     * @return whether it is an attendance with equal answers
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Attendance that && this.mapFound == that.mapFound
                && this.present.equals(that.present) && this.unknown.equals(that.unknown);
    }

    /**
     * Returns a hash code of the answers.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.mapFound, this.present, this.unknown);
    }

    /**
     * Returns the answers for logs and test failures.
     *
     * @return the text
     */
    @NotNull
    @Override
    public String toString() {
        return "Attendance[mapFound=" + this.mapFound + ", present=" + this.present + ", unknown=" + this.unknown
                + "]";
    }

    /**
     * Collects an attendance, also for a fake service in a dependent module's tests.
     *
     * <p>Not safe for use by several threads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Whether the map exists.
         */
        private boolean mapFound = true;

        /**
         * The characters on the map so far.
         */
        @NotNull
        private final List<Presence> present = new ArrayList<>();

        /**
         * The characters without a position so far.
         */
        @NotNull
        private final Map<CharacterRef, Whereabout.Nowhere> unknown = new LinkedHashMap<>();

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Says whether the map was found.
         *
         * @param found whether it was; {@code true} unless said otherwise
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder mapFound(final boolean found) {
            this.mapFound = found;
            return this;
        }

        /**
         * Adds a character on the map.
         *
         * @param presence the character and its position
         * @return this builder
         * @throws NullPointerException if {@code presence} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder present(@NotNull final Presence presence) {
            this.present.add(Objects.requireNonNull(presence, "presence"));
            return this;
        }

        /**
         * Adds a character whose position is not known.
         *
         * @param character the character
         * @param nowhere   why it has none
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder unknown(@NotNull final CharacterRef character, @NotNull final Whereabout.Nowhere nowhere) {
            this.unknown.put(Objects.requireNonNull(character, "character"),
                    Objects.requireNonNull(nowhere, "nowhere"));
            return this;
        }

        /**
         * Builds the attendance.
         *
         * @return the attendance of what was said so far
         */
        @NotNull
        @Contract("-> new")
        public Attendance build() {
            return new Attendance(this);
        }
    }
}
