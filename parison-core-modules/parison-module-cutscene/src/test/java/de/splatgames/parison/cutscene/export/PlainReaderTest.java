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

import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.cutscene.step.KnownSteps;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * A game reads the open format with nothing but a JSON tree: this reader knows no class of Parison, goes through the
 * steps in order, takes the answer a player would pick and collects what changes in the world.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PlainReaderTest {

    /**
     * The festival changes its flag only on the first answer, and the step of a module that is off changes nothing
     * the reader knows of.
     */
    @Test
    @DisplayName("a plain JSON reader plays the festival along each answer")
    void festival() {
        final String files = Exports.export(Exports.golden("festival"), KnownSteps.of(CoreStepKinds::all)).files()
                .text(OpenSceneFormat.SCENE_FILE);
        final JsonNode scene = Exports.JSON.readTree(files);
        final JsonNode stored = Exports.stored("festival").path("steps").get(5).path("step").path("data")
                .path("effects").get(0);
        final List<JsonNode> first = play(scene, 0);
        assertThat(first).hasSize(1);
        assertThat(first.getFirst().path("flag")).isEqualTo(stored.path("flag"));
        assertThat(play(scene, 1)).isEmpty();
        assertThat(scene.path("requires").toString()).contains("outcomes");
    }

    /**
     * Plays a scene, always taking the same answer, and collects what changes in the world.
     *
     * @param scene  the scene file
     * @param answer which answer to take, counted from 0
     * @return the changes of the world, in order
     */
    @NotNull
    private static List<JsonNode> play(@NotNull final JsonNode scene, final int answer) {
        final List<JsonNode> world = new ArrayList<>();
        play(scene.path("steps"), answer, world);
        return world;
    }

    /**
     * Plays steps in order.
     *
     * @param steps  the steps
     * @param answer which answer to take
     * @param world  takes the changes of the world
     */
    private static void play(@NotNull final JsonNode steps, final int answer, @NotNull final List<JsonNode> world) {
        for (final JsonNode step : steps) {
            if (step.path("changes").isArray()) {
                step.path("changes").forEach(change -> {
                    if (change.has("world")) {
                        world.add(change.path("world"));
                    }
                });
            }
            final JsonNode outcomes = step.path("outcomes");
            if (outcomes.size() > 0) {
                final JsonNode taken = outcomes.get(Math.min(answer, outcomes.size() - 1));
                taken.path("changes").forEach(change -> {
                    if (change.has("world")) {
                        world.add(change.path("world"));
                    }
                });
                play(taken.path("steps"), answer, world);
            }
        }
    }
}
