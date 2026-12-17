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

package de.splatgames.parison.map.api;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Which locations {@link Maps#locations(LocationQuery)} answers: by kind, by map and by name, at most a limit.
 *
 * <p>Every condition narrows: a location matches when its kind is one of {@link #kinds()} (any kind when empty), it
 * lies on {@link #map()} (any map when empty), and its name contains {@link #text()} ignoring case (any name when
 * blank).
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kinds the object kinds' ids, such as {@code acme.npc:npc-spot}; empty for any
 * @param map   the map document's id, or empty for every map
 * @param text  text the name contains, ignoring case; blank for any
 * @param limit the most locations to answer, 1 to {@value #MAX_LIMIT}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LocationQuery(@NotNull @Unmodifiable List<String> kinds,
                            @NotNull Optional<String> map,
                            @NotNull String text,
                            int limit) {

    /**
     * The most locations one query answers.
     */
    public static final int MAX_LIMIT = 1000;

    /**
     * The limit of {@link #all()}.
     */
    public static final int DEFAULT_LIMIT = 100;

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a kind is {@code null}
     * @throws IllegalArgumentException if the limit is outside 1 to {@value #MAX_LIMIT}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LocationQuery {
        kinds = List.copyOf(kinds);
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(text, "text");
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("A location query answers 1 to " + MAX_LIMIT + " locations, not "
                    + limit);
        }
    }

    /**
     * Returns the query of every location, at most {@value #DEFAULT_LIMIT}.
     *
     * @return the query
     */
    @NotNull
    @Contract(pure = true)
    public static LocationQuery all() {
        return new LocationQuery(List.of(), Optional.empty(), "", DEFAULT_LIMIT);
    }

    /**
     * Returns a copy that matches only locations of some kinds.
     *
     * @param kindIds the kinds' ids
     * @return the query
     * @throws NullPointerException if {@code kindIds} or one of them is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public LocationQuery withKinds(@NotNull final String... kindIds) {
        return new LocationQuery(List.of(Objects.requireNonNull(kindIds, "kindIds")), this.map, this.text,
                this.limit);
    }

    /**
     * Returns a copy that matches only locations of one map.
     *
     * @param mapId the map document's id
     * @return the query
     * @throws NullPointerException if {@code mapId} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public LocationQuery onMap(@NotNull final String mapId) {
        return new LocationQuery(this.kinds, Optional.of(Objects.requireNonNull(mapId, "mapId")), this.text,
                this.limit);
    }

    /**
     * Returns a copy that matches only names containing a text.
     *
     * @param part the text, compared ignoring case
     * @return the query
     * @throws NullPointerException if {@code part} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public LocationQuery named(@NotNull final String part) {
        return new LocationQuery(this.kinds, this.map, Objects.requireNonNull(part, "part"), this.limit);
    }

    /**
     * Returns a copy with another limit.
     *
     * @param most the most locations to answer, 1 to {@value #MAX_LIMIT}
     * @return the query
     * @throws IllegalArgumentException if the limit is outside 1 to {@value #MAX_LIMIT}
     */
    @NotNull
    @Contract("_ -> new")
    public LocationQuery limitedTo(final int most) {
        return new LocationQuery(this.kinds, this.map, this.text, most);
    }

    /**
     * Tells whether a name matches the text.
     *
     * @param name the name
     * @return {@code true} if the text is blank or the name contains it, ignoring case
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public boolean matchesName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.text.isBlank()
                || name.toLowerCase(Locale.ROOT).contains(this.text.strip().toLowerCase(Locale.ROOT));
    }
}
