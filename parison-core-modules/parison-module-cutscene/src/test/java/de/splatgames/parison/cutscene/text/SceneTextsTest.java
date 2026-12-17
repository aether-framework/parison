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

package de.splatgames.parison.cutscene.text;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.PartId;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.owned.DocumentTexts;
import de.splatgames.parison.translation.api.owned.OwnedSlot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A scene keeps its steps and their texts while the module that brought a step is off, while a step is newer than the
 * server and while a step is broken.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SceneTextsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final ModuleId FIREWORKS = ModuleId.of("acme.fireworks");

    private static final StepType<Banner> BANNER = StepType.of(PayloadType.of(FIREWORKS, "banner"), 1, Banner.class);

    private static final StepKind BANNER_KIND = StepKind.of(BANNER, LocalizedText.of("Banner"))
            .fields(FieldSchema.of(Field.of("color", LocalizedText.of("Color"), FieldType.TEXT).asMandatory()))
            .texts(banner -> List.of(TextSlot.builder("title").build(),
                    TextSlot.builder("subtitle").build())).changesNothing();

    private static final Extensions ON = Extensions.from(List.of(
            Contributed.of(CutsceneApi.STEP_KINDS, FIREWORKS, BANNER_KIND)));

    @NotNull
    static LongStream seeds() {
        return Seeds.of(25, LongStream.range(1, 1001).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("switching a module off, a newer step and a broken step lose no step and no text")
    void nothingIsLost(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 40; round++) {
            final ObjectNode json = scene(random);
            final Scene healthy = read(json);
            final List<String> written = names(SceneTexts.of(healthy, ON));

            assertKept(written, SceneTexts.of(healthy, Extensions.none()));

            final ObjectNode damaged = json.deepCopy();
            final List<Integer> broken = damage(damaged, random);
            final Scene read = read(damaged);
            assertThat(write(read)).isEqualTo(damaged);
            assertKept(written, SceneTexts.of(read, ON));

            final Scene edited = read.toBuilder().steps(read.steps().stream()
                    .map(step -> step.toBuilder().note("Louder").build()).toList()).build();
            broken.forEach(index -> assertThat(write(edited).path("steps").get(index).get("step"))
                    .isEqualTo(damaged.path("steps").get(index).get("step")));
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a text keeps its name when steps move, and a deleted step gives up only its own texts")
    void movingKeepsNames(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 40; round++) {
            final Scene scene = read(scene(random));
            final List<SceneStep> steps = new ArrayList<>(scene.steps());
            Collections.shuffle(steps, random);
            final Scene moved = scene.toBuilder().steps(steps).build();
            final List<String> written = names(SceneTexts.of(scene, ON));
            assertThat(names(SceneTexts.of(moved, ON))).containsExactlyInAnyOrderElementsOf(written);

            final SceneStep gone = steps.removeFirst();
            final String prefix = "step." + gone.id() + ".";
            final DocumentTexts left = SceneTexts.of(scene.toBuilder().steps(steps).build(), ON);
            assertThat(names(left)).containsExactlyInAnyOrderElementsOf(written.stream()
                    .filter(name -> !name.startsWith(prefix)).toList());
            assertThat(left.mayHold(prefix + "text")).isFalse();
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every step and answer with a valid id has texts of its own, whose names fit")
    void everyIdGivesItsOwnTexts(final long seed) {
        final Random random = new Random(seed);
        final Set<String> ids = new LinkedHashSet<>(List.of("a".repeat(PartId.MAX_LENGTH), StableIds.next()));
        while (ids.size() < 8) {
            ids.add(id(random));
        }
        final List<SceneStep> steps = ids.stream().map(id -> SceneStep.builder(id, CoreSteps.CHOICE.step(
                Choice.builder().answers(ids.stream().map(answer -> Answer.builder(answer).build()).toList())
                        .build())).build()).toList();

        final List<String> names = names(SceneTexts.of(Scene.builder("meeting").steps(steps).build(), ON));

        assertThat(names).doesNotHaveDuplicates().hasSize(ids.size() * ids.size())
                .allMatch(OwnerRef::isValidSlot);
        assertThat("step.".length() + PartId.MAX_LENGTH + ".".length() + TextSlot.MAX_NAME_LENGTH)
                .as("the longest name a step of any module can give a text")
                .isLessThanOrEqualTo(OwnerRef.MAX_SLOT_LENGTH);
    }

    @NotNull
    private static String id(@NotNull final Random random) {
        final String first = "abcxyz0189";
        final StringBuilder id = new StringBuilder().append(first.charAt(random.nextInt(first.length())));
        final int length = 1 + random.nextInt(PartId.MAX_LENGTH);
        while (id.length() < length) {
            id.append((first + "_-").charAt(random.nextInt(first.length() + 2)));
        }
        return id.toString();
    }

    private static void assertKept(@NotNull final List<String> written, @NotNull final DocumentTexts texts) {
        assertThat(written).allSatisfy(name -> assertThat(texts.mayHold(name)).as(name).isTrue());
    }

    @NotNull
    private static List<String> names(@NotNull final DocumentTexts texts) {
        return texts.slots().stream().map(OwnedSlot::name).toList();
    }

    @NotNull
    private static List<Integer> damage(@NotNull final ObjectNode scene, @NotNull final Random random) {
        final List<Integer> broken = new ArrayList<>();
        for (int index = 0; index < scene.path("steps").size(); index++) {
            final ObjectNode step = (ObjectNode) scene.path("steps").get(index);
            final ObjectNode payload = (ObjectNode) step.get("step");
            switch (random.nextInt(6)) {
                case 0 -> payload.put("version", 9).putObject("data").put("says", "something new");
                case 1 -> payload.put("data", "torn");
                case 2 -> payload.put("$payload", "acme.gone:dance");
                case 3 -> payload.remove("version");
                case 4 -> step.put("step", 5);
                default -> {
                    continue;
                }
            }
            broken.add(index);
        }
        return broken;
    }

    @NotNull
    private static ObjectNode scene(@NotNull final Random random) {
        final ObjectNode scene = JSON.createObjectNode().put("key", "meeting");
        final int steps = 1 + random.nextInt(6);
        for (int index = 0; index < steps; index++) {
            final ObjectNode step = scene.withArray("steps").addObject().put("id", "s" + index);
            final ObjectNode payload = step.putObject("step");
            switch (random.nextInt(4)) {
                case 0 -> payload.put("$payload", "core.cutscene:line").put("version", 1).putObject("data")
                        .put("speaker", "mira");
                case 1 -> {
                    payload.put("$payload", "core.cutscene:choice").put("version", 1);
                    final ObjectNode data = payload.putObject("data");
                    data.withArray("answers").addObject().put("id", "yes");
                    data.withArray("answers").addObject().put("id", "no");
                }
                case 2 -> payload.put("$payload", "core.cutscene:wait").put("version", 1).putObject("data")
                        .put("millis", 500);
                default -> payload.put("$payload", "acme.fireworks:banner").put("version", 1).putObject("data")
                        .put("color", "red");
            }
        }
        return scene;
    }

    @NotNull
    private static Scene read(@NotNull final JsonNode json) {
        return Scene.CODEC.parse(JsonNodeOps.INSTANCE, json).getOrThrow(IllegalArgumentException::new);
    }

    @NotNull
    private static JsonNode write(@NotNull final Scene scene) {
        return Scene.CODEC.encodeStart(JsonNodeOps.INSTANCE, scene).getOrThrow(IllegalArgumentException::new);
    }

    /**
     * The data of a step of another module.
     *
     * @param color the color of the banner
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Banner(@NotNull String color) {
    }
}
