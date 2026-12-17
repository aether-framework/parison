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

package de.splatgames.parison.npc.api.character;

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.npc.api.relation.Relation;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.social.Social;
import de.splatgames.parison.translation.api.StringRef;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The values of a character or an archetype that another can inherit and override, one by one.
 *
 * <p>Every value is optional: an empty value is inherited from the archetype the character inherits from, or, with no
 * archetype, takes its default. A list or map that is present replaces the inherited one as a whole, so an empty list
 * that is present means "none", not "inherited".
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name        the name the game shows, a string of a translation table
 * @param description the description the game shows, a string of a translation table
 * @param role        the key of the character's role in the cast
 * @param homes       the places the character lives at, the first whose condition holds applying; distinct ids
 * @param appearance  how the character looks
 * @param portraits   the portrait for each expression, by the expression's stable id
 * @param schedule    where the character goes over the day
 * @param relations   the character's ties to others; distinct ids
 * @param social      how the player can befriend the character
 * @param walkSpeed   how fast the character walks, in tiles per second; finite and above 0
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CharacterValues(@NotNull Optional<StringRef> name,
                              @NotNull Optional<StringRef> description,
                              @NotNull Optional<String> role,
                              @NotNull Optional<@Unmodifiable List<Home>> homes,
                              @NotNull Optional<Appearance> appearance,
                              @NotNull Optional<@Unmodifiable Map<String, AssetRef>> portraits,
                              @NotNull Optional<Schedule> schedule,
                              @NotNull Optional<@Unmodifiable List<Relation>> relations,
                              @NotNull Optional<Social> social,
                              @NotNull Optional<Double> walkSpeed) {

    /**
     * The values that inherit everything.
     */
    @NotNull
    public static final CharacterValues INHERIT_ALL = new CharacterValues(Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty());

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component, an element, or a key or value of {@code portraits} is
     *                                  {@code null}
     * @throws IllegalArgumentException if the role key is not valid, two homes or relations share an id, a portrait's
     *                                  expression is not a stable id, or the walk speed is not finite and above 0
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CharacterValues {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(role, "role").ifPresent(key -> Checks.key(key, "a role"));
        homes = Objects.requireNonNull(homes, "homes").map(List::copyOf);
        homes.ifPresent(list -> Checks.distinct(list, Home::id, "homes"));
        Objects.requireNonNull(appearance, "appearance");
        portraits = Objects.requireNonNull(portraits, "portraits").map(CharacterValues::copyPortraits);
        Objects.requireNonNull(schedule, "schedule");
        relations = Objects.requireNonNull(relations, "relations").map(List::copyOf);
        relations.ifPresent(list -> Checks.distinct(list, Relation::id, "relations"));
        Objects.requireNonNull(social, "social");
        Objects.requireNonNull(walkSpeed, "walkSpeed").ifPresent(speed -> {
            if (!Double.isFinite(speed) || speed <= 0) {
                throw new IllegalArgumentException("A walk speed is finite and above 0, not " + speed);
            }
        });
    }

    /**
     * Copies the portraits, keeping their order.
     *
     * @param portraits the portraits by expression id
     * @return the unmodifiable copy
     * @throws NullPointerException     if a key or value is {@code null}
     * @throws IllegalArgumentException if a key is not a stable id
     */
    @NotNull
    private static Map<String, AssetRef> copyPortraits(@NotNull final Map<String, AssetRef> portraits) {
        final Map<String, AssetRef> copy = new LinkedHashMap<>();
        portraits.forEach((expression, asset) ->
                copy.put(Checks.stableId(expression, "An expression"), Objects.requireNonNull(asset, "asset")));
        return Collections.unmodifiableMap(copy);
    }
}
