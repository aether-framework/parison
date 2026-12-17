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

package de.splatgames.parison.world.api.condition;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Who and where a condition is evaluated for: the character it belongs to, the place it is asked at, and where the
 * player and other characters are.
 *
 * <p>A {@link Subject} is resolved against the scope: {@link Subject#THIS} is {@link #self()}, {@link Subject#HERE}
 * is {@link #here()}, {@link Subject#PLAYER} is {@link #player()}, and a named character is looked up by its document
 * id in {@link #characters()}. What the scope does not know stays unknown; a term that needs it answers
 * {@link Truth#UNKNOWN}, never false.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param self       the character the condition belongs to, or empty
 * @param here       the place the condition is asked at, or empty
 * @param player     where the player is, or empty
 * @param characters where characters are, by their document id
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ConditionScope(@NotNull Optional<DocumentRef> self,
                             @NotNull Optional<LocationRef> here,
                             @NotNull Optional<LocationRef> player,
                             @NotNull @Unmodifiable Map<String, LocationRef> characters) {

    /**
     * The scope that knows nothing: no character, no place, no positions.
     */
    @NotNull
    public static final ConditionScope EMPTY = new ConditionScope(Optional.empty(), Optional.empty(),
            Optional.empty(), Map.of());

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component, a key or a location is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConditionScope {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(here, "here");
        Objects.requireNonNull(player, "player");
        final Map<String, LocationRef> copy = new LinkedHashMap<>();
        Objects.requireNonNull(characters, "characters").forEach((id, location) ->
                copy.put(Objects.requireNonNull(id, "id"), Objects.requireNonNull(location, "location")));
        characters = Collections.unmodifiableMap(copy);
    }

    /**
     * Returns the scope of a character's own condition, knowing nothing else.
     *
     * @param character the character
     * @return the scope
     * @throws NullPointerException if {@code character} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static ConditionScope of(@NotNull final DocumentRef character) {
        return new ConditionScope(Optional.of(character), Optional.empty(), Optional.empty(), Map.of());
    }

    /**
     * Returns a copy that knows where a character is.
     *
     * @param character the character
     * @param location  where it is
     * @return the copy
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public ConditionScope withCharacterAt(@NotNull final DocumentRef character, @NotNull final LocationRef location) {
        final Map<String, LocationRef> copy = new LinkedHashMap<>(this.characters);
        copy.put(Objects.requireNonNull(character, "character").id(), Objects.requireNonNull(location, "location"));
        return new ConditionScope(this.self, this.here, this.player, copy);
    }

    /**
     * Returns a copy asked at a place.
     *
     * @param location the place
     * @return the copy
     * @throws NullPointerException if {@code location} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ConditionScope withHere(@NotNull final LocationRef location) {
        return new ConditionScope(this.self, Optional.of(location), this.player, this.characters);
    }

    /**
     * Returns a copy that knows where the player is.
     *
     * @param location where the player is
     * @return the copy
     * @throws NullPointerException if {@code location} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ConditionScope withPlayerAt(@NotNull final LocationRef location) {
        return new ConditionScope(this.self, this.here, Optional.of(location), this.characters);
    }

    /**
     * Returns the character a subject names: {@link #self()} for {@link Subject#THIS}, the named character for
     * {@link Subject.Named}, nothing for the place and the player.
     *
     * @param subject the subject
     * @return the character, or empty
     * @throws NullPointerException if {@code subject} is {@code null}
     */
    @NotNull
    public Optional<DocumentRef> character(@NotNull final Subject subject) {
        return switch (Objects.requireNonNull(subject, "subject")) {
            case Subject.This ignored -> this.self;
            case Subject.Named named -> Optional.of(named.character());
            case Subject.Here ignored -> Optional.empty();
            case Subject.Player ignored -> Optional.empty();
        };
    }

    /**
     * Returns where a subject is, if the scope knows it.
     *
     * @param subject the subject
     * @return the location, or empty
     * @throws NullPointerException if {@code subject} is {@code null}
     */
    @NotNull
    public Optional<LocationRef> locationOf(@NotNull final Subject subject) {
        return switch (Objects.requireNonNull(subject, "subject")) {
            case Subject.Here ignored -> this.here;
            case Subject.Player ignored -> this.player;
            case Subject.This ignored -> this.self.map(character -> this.characters.get(character.id()));
            case Subject.Named named -> Optional.ofNullable(this.characters.get(named.character().id()));
        };
    }
}
