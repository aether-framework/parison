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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatRefusal;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Exports scenes in the open format for the tests, in a project where every cell is 16 pixels, every place is called
 * {@code Well} and the flag {@code f} is called {@code fireworks_seen}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Exports {

    /**
     * Reads and writes JSON.
     */
    @NotNull
    static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Not instantiable.
     */
    private Exports() {
    }

    /**
     * Reads a stored scene of the test resources.
     *
     * @param name the name, such as {@code festival}
     * @return the scene
     */
    @NotNull
    static Scene golden(@NotNull final String name) {
        return read(stored(name));
    }

    /**
     * Reads the stored JSON of a scene of the test resources.
     *
     * @param name the name
     * @return the stored JSON
     */
    @NotNull
    static JsonNode stored(@NotNull final String name) {
        try (InputStream stream = Objects.requireNonNull(
                Exports.class.getResourceAsStream("/golden/" + name + "-v1.json"))) {
            return JSON.readTree(stream);
        } catch (final IOException failed) {
            throw new IllegalStateException(failed);
        }
    }

    /**
     * Reads a scene from stored JSON.
     *
     * @param stored the JSON
     * @return the scene
     */
    @NotNull
    static Scene read(@NotNull final JsonNode stored) {
        return Scene.CODEC.parse(JsonNodeOps.INSTANCE, stored).result().orElseThrow();
    }

    /**
     * Returns what the ids of a scene are called, with the words given.
     *
     * @param scene the scene
     * @param words the words of each text key by language
     * @return the names
     */
    @NotNull
    static ProjectNames names(@NotNull final Scene scene, @NotNull final Map<String, Map<String, String>> words) {
        return new ProjectNames(scene, ProjectNames.owner(scene, "Scene"), Exports::position,
                place -> Optional.of("Well"), Map.of("mira", "mira"), Map.of("f", "fireworks_seen"), Map.of(),
                key -> words.getOrDefault(key, Map.of()));
    }

    /**
     * Returns where a spot lies, 16 pixels a cell.
     *
     * @param spot the spot
     * @return the place; empty for somebody's side
     */
    @NotNull
    static Optional<Ground.Position> position(@NotNull final Spot spot) {
        final Optional<Ground.Position> cell = spot.as(Spot.CELL).map(at -> new Ground.Position(at.map(),
                new Point(at.x() * 16 + 8, at.y() * 16 + 8), at.x(), at.y()));
        final Optional<Ground.Position> free = spot.as(Spot.FREE).map(at -> new Ground.Position(at.map(),
                new Point(at.x(), at.y()), (int) Math.floor(at.x() / 16), (int) Math.floor(at.y() / 16)));
        final Optional<Ground.Position> place = spot.as(Spot.PLACE).map(at -> new Ground.Position(at.map(),
                new Point(8, 8), 0, 0));
        return cell.or(() -> free).or(() -> place);
    }

    /**
     * Exports a scene with no words written.
     *
     * @param scene the scene
     * @param kinds the kinds of steps there are
     * @return what came out
     */
    @NotNull
    static Result export(@NotNull final Scene scene, @NotNull final KnownSteps kinds) {
        return export(scene, kinds, Map.of(), List.of());
    }

    /**
     * Exports a scene.
     *
     * @param scene the scene
     * @param kinds the kinds of steps there are
     * @param words the words of each text key by language
     * @param found what the check found
     * @return what came out
     */
    @NotNull
    static Result export(@NotNull final Scene scene, @NotNull final KnownSteps kinds,
                         @NotNull final Map<String, Map<String, String>> words, @NotNull final List<Problem> found) {
        final ExportedScene exported = SceneExporter.of("0193b0a0-0000-7000-8000-00000000ffff", "Scene", kinds,
                names(scene, words));
        final OpenSceneFormat format = new OpenSceneFormat(kinds);
        return new Result(format.refusal(exported), format.write(exported, found));
    }

    /**
     * What an export gave.
     *
     * @param refusal why the format refuses the scene, if it does
     * @param files   the files written
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull Optional<FormatRefusal> refusal, @NotNull FileSet files) {

        /**
         * Returns the scene file.
         *
         * @return its JSON
         */
        @NotNull
        JsonNode scene() {
            assertThat(this.files.paths()).contains(OpenSceneFormat.SCENE_FILE);
            return JSON.readTree(this.files.text(OpenSceneFormat.SCENE_FILE));
        }
    }
}
