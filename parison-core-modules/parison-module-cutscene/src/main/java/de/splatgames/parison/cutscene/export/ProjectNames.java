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

package de.splatgames.parison.cutscene.export;

import de.splatgames.parison.cutscene.api.export.ExportedCastMember;
import de.splatgames.parison.cutscene.api.export.ExportedSpot;
import de.splatgames.parison.cutscene.api.export.ExportedText;
import de.splatgames.parison.cutscene.api.export.SceneNames;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * What the ids of one scene are called in its project: places in pixels and cells, characters, flags and variables by
 * their keys, and texts by their keys with the words of each language.
 *
 * <p>A name that cannot be found is never invented: a spot stays empty, and a flag, variable or character keeps its id,
 * so the export shows it as it is stored.
 *
 * @param scene      the scene
 * @param owner      the start of the keys of the scene's texts, {@code scene.<key>}
 * @param positions  where a spot lies on its map, if anywhere
 * @param places     the name of a place, if the map knows it
 * @param characters the key of each character by its document id
 * @param flags      the key of each flag by its id
 * @param variables  the key of each variable by its id
 * @param words      the words of a text by language, by the text's key; empty if nobody wrote any
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ProjectNames(@NotNull Scene scene, @NotNull String owner,
                    @NotNull Function<Spot, Optional<Ground.Position>> positions,
                    @NotNull Function<LocationRef, Optional<String>> places,
                    @NotNull Map<String, String> characters, @NotNull Map<String, String> flags,
                    @NotNull Map<String, String> variables,
                    @NotNull Function<String, Map<String, String>> words) implements SceneNames {

    /**
     * Checks the components and copies the maps.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ProjectNames {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(places, "places");
        characters = Map.copyOf(characters);
        flags = Map.copyOf(flags);
        variables = Map.copyOf(variables);
        Objects.requireNonNull(words, "words");
    }

    /**
     * Returns the start of the text keys of a scene, as its texts are stored.
     *
     * @param scene the scene
     * @param name  the name of the document, used while the scene has no key
     * @return {@code scene.<key>}
     */
    @NotNull
    static String owner(@NotNull final Scene scene, @NotNull final String name) {
        return "scene." + (scene.key().isBlank() ? name : scene.key());
    }

    /**
     * Returns where a spot lies, with its cell only if it is a cell or a place on the map.
     *
     * @param spot the spot
     * @return the place on the map; empty if it depends on somebody or the map does not know it
     */
    @NotNull
    @Override
    public Optional<ExportedSpot> spot(@NotNull final Spot spot) {
        final boolean onCell = spot.as(Spot.CELL).isPresent() || spot.as(Spot.PLACE).isPresent();
        return this.positions.apply(spot).map(position -> {
            ExportedSpot found = ExportedSpot.of(position.map(), position.point().x(), position.point().y());
            if (onCell) {
                found = found.withCell(new CellPoint(position.cellX(), position.cellY()));
            }
            final Optional<String> place = spot.as(Spot.PLACE).flatMap(this.places);
            if (place.isPresent()) {
                found = found.withPlace(place.get());
            }
            return spot.layer().map(found::withLayer).orElse(found);
        });
    }

    /**
     * Returns somebody of the cast with the key of their character, or their id in the cast.
     *
     * @param id the id in the cast
     * @return the cast member, or empty if nobody has the id
     */
    @NotNull
    @Override
    public Optional<ExportedCastMember> member(@NotNull final String id) {
        return this.scene.cast(id).map(this::exported);
    }

    /**
     * Returns a cast member as the export sees them.
     *
     * @param member the member
     * @return the member with key and start
     */
    @NotNull
    ExportedCastMember exported(@NotNull final CastMember member) {
        final String key = member.participant().flatMap(Participant::character)
                .map(character -> this.characters.get(character.character().id())).orElse(member.id());
        final ExportedCastMember exported = ExportedCastMember.of(key, member);
        return member.from().flatMap(CastStart::spot).flatMap(this::spot).map(exported::startingAt).orElse(exported);
    }

    /**
     * Returns a text of a step: its key for the engine, with the words written so far.
     *
     * @param step the id of the step
     * @param slot the name of the text in the step
     * @return the text; without words if nobody wrote any
     */
    @NotNull
    @Override
    public ExportedText text(@NotNull final String step, @NotNull final String slot) {
        final String key = this.owner + ".step." + step + "." + slot;
        return new ExportedText(key, this.words.apply(key));
    }

    /**
     * Returns the key of a flag.
     *
     * @param flag the flag
     * @return the key, or the flag's id if the world does not declare it
     */
    @NotNull
    @Override
    public String key(@NotNull final FlagRef flag) {
        return this.flags.getOrDefault(flag.flag(), flag.flag());
    }

    /**
     * Returns the key of a variable.
     *
     * @param variable the variable
     * @return the key, or the variable's id if the world does not declare it
     */
    @NotNull
    @Override
    public String key(@NotNull final VariableRef variable) {
        return this.variables.getOrDefault(variable.variable(), variable.variable());
    }
}
