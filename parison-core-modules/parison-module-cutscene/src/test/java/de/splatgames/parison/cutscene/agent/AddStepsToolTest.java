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

package de.splatgames.parison.cutscene.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.cutscene.agent.SceneAgents.AddSteps;
import de.splatgames.parison.cutscene.agent.SceneAgents.AddedSteps;
import de.splatgames.parison.cutscene.agent.SceneAgents.ChangedScene;
import de.splatgames.parison.cutscene.agent.SceneAgents.FoundScenes;
import de.splatgames.parison.cutscene.agent.SceneAgents.MoveStep;
import de.splatgames.parison.cutscene.agent.SceneAgents.NewStep;
import de.splatgames.parison.cutscene.agent.SceneAgents.Place;
import de.splatgames.parison.cutscene.agent.SceneAgents.ReadScenes;
import de.splatgames.parison.cutscene.agent.SceneAgents.RemoveSteps;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolRef;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Adding steps as an agent: any kind lands at the place asked for, in the editor's order, with the texts it can hold
 * named; every rule of the editor refuses the whole call and writes nothing. A seeded run of adds, moves and removals
 * against a model of the tree checks that no step is lost, misplaced or left in a place that is gone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AddStepsToolTest {

    /**
     * The id of the scene in the project.
     */
    private static final String ID = "0193b0a0-0000-7000-8000-00000000aaaa";

    /**
     * The id of a line.
     */
    private static final String LINE = "core.cutscene:line";

    /**
     * The id of a wait.
     */
    private static final String WAIT = "core.cutscene:wait";

    /**
     * The id of a choice.
     */
    private static final String CHOICE = "core.cutscene:choice";

    /**
     * The id of a condition.
     */
    private static final String IF = "core.cutscene:if";

    /**
     * A kind of another module whose form needs one field and takes a number.
     */
    @NotNull
    private static final StepKind BOW_KIND = StepKind.of(StepType.of(PayloadType.of(ModuleId.of("toy.steps"), "bow"),
                    1, Bow.class), LocalizedText.of("Bow"))
            .fields(FieldSchema.of(Field.of("who", LocalizedText.of("Who"), FieldType.TEXT).asMandatory(),
                    Field.of("depth", LocalizedText.of("Depth"), FieldType.INT)))
            .changesNothing();

    /**
     * The id of {@link #BOW_KIND}.
     */
    @NotNull
    private static final String BOW = "toy.steps:bow";

    /**
     * The tester of the module.
     */
    private final ModuleTester tester = ModuleTester.of(CutsceneModule.class);

    /**
     * Steps added without a place come at the end of the scene, in the order given, with new ids, their texts and
     * the fields they still need; the stored scene holds exactly them.
     */
    @Test
    @DisplayName("steps added at the end keep their order and name their texts and missing fields")
    void addsAtTheEnd() {
        final Scene scene = scene("a", "b");
        final ToolRunResult<AddedSteps> result = run(add(scene, null, null, step(LINE, "{\"speaker\": \"mira\"}"),
                step(IF, null), step(WAIT, "{\"millis\": 500}")), scene);

        final AddedSteps added = result.requireOutput();
        assertThat(added.added()).hasSize(3);
        final String line = added.added().get(0).id();
        assertThat(added.added().get(0).texts()).containsExactly("step." + line + ".text");
        assertThat(added.added().get(1).missing()).contains("when");
        assertThat(added.added().get(2).missing()).isEmpty();
        final Scene stored = result.applied().document(CutsceneApi.SCENE, ID);
        assertThat(ids(stored)).containsExactly("a", "b", line, added.added().get(1).id(), added.added().get(2).id());
        assertThat(added.version()).isEqualTo(SceneVersions.of(stored));
        assertThat(added.steps()).isEqualTo(5);
    }

    /**
     * {@code start} puts the steps first, a sibling puts them after it and after everything inside it.
     */
    @Test
    @DisplayName("steps go first, or after a sibling and all it holds")
    void placesAfterSibling() {
        final Scene scene = Scene.builder("k").steps(List.of(wait("a"), memory("m"),
                wait("x", new Inside("m", "inside")), wait("b"))).build();

        final Scene first = run(add(scene, null, "start", step(WAIT, null)), scene).applied()
                .document(CutsceneApi.SCENE, ID);
        assertThat(ids(first).getFirst()).isNotIn("a", "m", "x", "b");
        assertThat(ids(first).subList(1, 5)).containsExactly("a", "m", "x", "b");

        final ToolRunResult<AddedSteps> after = run(add(scene, null, "m", step(WAIT, null)), scene);
        final String id = after.requireOutput().added().getFirst().id();
        assertThat(ids(after.applied().document(CutsceneApi.SCENE, ID))).containsExactly("a", "m", "x", id, "b");
    }

    /**
     * Steps added into an empty outcome follow the step that holds it; a choice's answers get ids, and its new
     * answers are places right away.
     */
    @Test
    @DisplayName("steps go into an outcome, and a new choice's answers get ids")
    void addsIntoOutcomes() {
        final Scene scene = Scene.builder("k").steps(List.of(wait("a"), memory("m"), wait("b"))).build();
        final ToolRunResult<AddedSteps> into = run(add(scene, new Place("m", "inside"), null,
                step(CHOICE, "{\"answers\": [{}, {\"id\": \"no\"}]}")), scene);
        final Scene stored = into.applied().document(CutsceneApi.SCENE, ID);
        final String choice = into.requireOutput().added().getFirst().id();
        assertThat(ids(stored)).containsExactly("a", "m", choice, "b");
        final SceneStep made = stored.steps().get(2);
        assertThat(made.inside()).contains(new Inside("m", "inside"));
        final List<String> ways = AddStepsTool.waysOf(made, de.splatgames.parison.cutscene.step.KnownSteps.of(
                () -> List.copyOf(CoreStepKinds.all())));
        assertThat(ways).hasSize(2).contains("no");
        assertThat(into.requireOutput().added().getFirst().texts()).contains("step." + choice + ".answer.no");

        final ToolRunResult<AddedSteps> deeper = run(add(stored, new Place(choice, ways.getFirst()), null,
                step(WAIT, null)), stored);
        assertThat(deeper.failed()).isFalse();
        assertThat(deeper.applied().document(CutsceneApi.SCENE, ID).steps().get(3).inside())
                .contains(new Inside(choice, ways.getFirst()));
    }

    /**
     * A step starts with or after a step before it in the same place, or the previous one of the call.
     */
    @Test
    @DisplayName("starts with or after an earlier step, or the previous new one")
    void starts() {
        final Scene scene = scene("a");
        final NewStep with = new NewStep(WAIT, Optional.empty(), Optional.of("a"), Optional.empty(), Optional.of(200),
                Optional.empty(), Optional.empty(), Optional.empty());
        final NewStep after = new NewStep(LINE, Optional.empty(), Optional.empty(), Optional.of("previous"),
                Optional.empty(), Optional.of(300), Optional.of(false), Optional.of("note"));
        final ToolRunResult<AddedSteps> result = run(add(scene, null, null, with, after), scene);
        final Scene stored = result.applied().document(CutsceneApi.SCENE, ID);
        final SceneStep first = stored.steps().get(1);
        final SceneStep second = stored.steps().get(2);
        assertThat(first.start().with()).contains("a");
        assertThat(first.start().delay()).isEqualTo(200);
        assertThat(second.start().after()).contains(first.id());
        assertThat(second.length()).hasValue(300);
        assertThat(second.holds()).isFalse();
        assertThat(second.note()).contains("note");
    }

    /**
     * Every rule refuses the whole call: nothing is written and the answer says why.
     */
    @Test
    @DisplayName("every editor rule refuses the whole call and writes nothing")
    void refuses() {
        final Scene scene = Scene.builder("k").steps(List.of(wait("a"), memory("m"),
                wait("x", new Inside("m", "inside")))).build();
        final List<AddSteps> wrong = List.of(
                add(scene, null, null),
                add(scene, null, null, step("core.cutscene:nothing", null)),
                add(scene, null, null, step(WAIT, "[1]")),
                add(scene, null, null, step(WAIT, "{not json")),
                add(scene, null, null, step(WAIT, "{\"millis\": \"long\"}")),
                add(scene, null, null, step(WAIT, "{\"millis\": 100, \"text\": \"Hello\"}")),
                add(scene, null, null, step(LINE, "{\"speaker\": 42}")),
                add(scene, null, null, step(LINE, "{\"text\": \"Hello\"}")),
                add(scene, null, null, new NewStep(WAIT, Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.of(500), Optional.empty(), Optional.empty())),
                add(scene, null, null, step(CHOICE, "{\"answers\": [{},{},{},{},{},{},{},{},{}]}")),
                add(scene, null, null, step(CHOICE, "{\"answers\": [{\"id\": \"Bad Id\"}]}")),
                add(scene, null, null, step(CHOICE, "{\"answers\": [{\"id\": \"a\"}, {\"id\": \"a\"}]}")),
                add(scene, new Place("gone", "inside"), null, step(WAIT, null)),
                add(scene, new Place("m", "then"), null, step(WAIT, null)),
                add(scene, new Place("a", "inside"), null, step(WAIT, null)),
                add(scene, null, "x", step(WAIT, null)),
                add(scene, null, "nobody", step(WAIT, null)),
                add(scene, null, null, new NewStep(WAIT, Optional.empty(), Optional.of("x"), Optional.empty(),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty())),
                add(scene, null, "start", new NewStep(WAIT, Optional.empty(), Optional.of("a"), Optional.empty(),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty())),
                add(scene, null, null, new NewStep(WAIT, Optional.empty(), Optional.of("a"), Optional.of("a"),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty())),
                add(scene, null, null, new NewStep(WAIT, Optional.empty(), Optional.empty(), Optional.of("previous"),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty())),
                add(scene, null, null, new NewStep(WAIT, Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.of(100), Optional.empty(), Optional.empty(), Optional.empty())),
                new AddSteps(ID, "stale", Optional.empty(), Optional.empty(), List.of(step(WAIT, null))),
                new AddSteps("0193b0a0-0000-7000-8000-00000000bbbb", SceneVersions.of(scene), Optional.empty(),
                        Optional.empty(), List.of(step(WAIT, null))));
        for (final AddSteps input : wrong) {
            final ToolRunResult<AddedSteps> result = run(input, scene);
            assertThat(result.failed()).as(input.toString()).isTrue();
            assertThat(result.edits()).as(input.toString()).isEmpty();
            assertThat(result.failure()).as(input.toString()).startsWith("Nothing was written");
        }
    }

    /**
     * Fields are checked against the kind's form even while a field is still missing: a value of the wrong type or a
     * field the form lacks refuses the step, and the answer lists the form so the agent can write the data.
     */
    @Test
    @DisplayName("fields are type-checked while others are missing, and a refusal lists the form")
    void checksFieldsWhileMissing() {
        final Scene scene = scene("a");
        final List<StepKind> kinds = new ArrayList<>(CoreStepKinds.all());
        kinds.add(BOW_KIND);
        final ToolRunResult<AddedSteps> wrongType = run(SceneAgents.SCENE_STEPS_ADD,
                add(scene, null, null, step(BOW, "{\"depth\": \"deep\"}")), scene, kinds);
        assertThat(wrongType.failed()).isTrue();
        assertThat(wrongType.edits()).isEmpty();
        assertThat(wrongType.failure()).startsWith("Nothing was written").contains("depth")
                .contains("Its fields are: who (text, needed), depth (int)");
        final ToolRunResult<AddedSteps> unknown = run(SceneAgents.SCENE_STEPS_ADD,
                add(scene, null, null, step(BOW, "{\"depth\": 2, \"height\": 3}")), scene, kinds);
        assertThat(unknown.failed()).isTrue();
        assertThat(unknown.edits()).isEmpty();
        assertThat(unknown.failure()).contains("height");
        final ToolRunResult<AddedSteps> unfinished = run(SceneAgents.SCENE_STEPS_ADD,
                add(scene, null, null, step(BOW, "{\"depth\": 2}")), scene, kinds);
        assertThat(unfinished.failed()).isFalse();
        assertThat(unfinished.requireOutput().added().getFirst().missing()).containsExactly("who");

        final String walk = "core.cutscene:walk";
        for (final String data : List.of("{\"who\": 42}", "{\"who\": \"mira\"}", "{\"to\": \"nowhere\"}")) {
            final ToolRunResult<AddedSteps> walked = run(add(scene, null, null, step(walk, data)), scene);
            assertThat(walked.failed()).as(data).isTrue();
            assertThat(walked.edits()).as(data).isEmpty();
            assertThat(walked.failure()).as(data).startsWith("Nothing was written");
        }

        final ToolRunResult<AddedSteps> line = run(add(scene, null, null, step(LINE, "{\"speaker\": 42}")), scene);
        assertThat(line.failure()).startsWith("Nothing was written").contains("Its fields are: speaker");
        final ToolRunResult<AddedSteps> timed = run(add(scene, null, null, new NewStep(WAIT, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(500), Optional.empty(),
                Optional.empty())), scene);
        assertThat(timed.failure()).startsWith("Nothing was written").contains("length");
        final ToolRunResult<AddedSteps> said = run(add(scene, null, null, new NewStep(LINE, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(500), Optional.empty(),
                Optional.empty())), scene);
        assertThat(said.failed()).isFalse();
    }

    /**
     * A full scene refuses more steps, and places reach as deep as the editor lets them: a step comes into a place
     * eight deep, as the editor's own deepest place takes one, but not into one nine deep.
     */
    @Test
    @DisplayName("a full scene and a place deeper than the editor's deepest refuse more steps")
    void limits() {
        final List<SceneStep> many = new ArrayList<>();
        for (int index = 0; index < AddStepsTool.MOST_STEPS; index++) {
            many.add(wait("s" + index));
        }
        final Scene full = Scene.builder("k").steps(many).build();
        assertThat(run(add(full, null, null, step(WAIT, null)), full).failed()).isTrue();

        final List<SceneStep> nested = new ArrayList<>();
        Inside in = null;
        for (int depth = 0; depth <= AddStepsTool.MOST_DEPTH; depth++) {
            nested.add(SceneStep.builder("m" + depth, CoreSteps.MEMORY.step(memoryData())).inside(in).build());
            in = new Inside("m" + depth, "inside");
        }
        final Scene deep = Scene.builder("k").steps(nested).build();
        assertThat(AddStepsTool.depthOf(deep.steps(), new Inside("m7", "inside"))).isEqualTo(AddStepsTool.MOST_DEPTH);
        assertThat(run(add(deep, new Place("m6", "inside"), null, step(WAIT, null)), deep).failed()).isFalse();
        assertThat(run(add(deep, new Place("m7", "inside"), null, step(IF, null)), deep).failed()).isFalse();
        final ToolRunResult<AddedSteps> tooDeep = run(add(deep, new Place("m8", "inside"), null, step(WAIT, null)),
                deep);
        assertThat(tooDeep.failed()).isTrue();
        assertThat(tooDeep.edits()).isEmpty();
    }

    /**
     * Seeded adds into random places, moves and removals against a model tree: the steps of every place come in the
     * model's order and none is lost or invented, every step lies in a place that is there, no deeper than allowed,
     * every start points to an earlier step of the same place, and the scene's own check finds no step without a
     * place and none it cannot read.
     */
    @Test
    @DisplayName("seeded adds, moves and removals keep the scene a valid tree that matches a model")
    void model() {
        for (long seed = 1; seed <= 30; seed++) {
            final Random random = new Random(seed);
            final Map<String, List<String>> children = new HashMap<>();
            children.put("", new ArrayList<>());
            final Map<String, String> placeOf = new HashMap<>();
            Scene scene = Scene.builder("k").steps(List.of()).build();
            for (int turn = 0; turn < 20; turn++) {
                final String context = "seed " + seed + " turn " + turn;
                final List<String> places = new ArrayList<>(children.keySet());
                java.util.Collections.sort(places);
                final int roll = random.nextInt(10);
                if (roll < 7 || scene.steps().isEmpty()) {
                    final String place = places.get(random.nextInt(places.size()));
                    final List<String> siblings = children.get(place);
                    final int spot = random.nextInt(siblings.size() + 2);
                    final String after = spot == 0 ? null : spot == 1 ? "start" : siblings.get(spot - 2);
                    final String kind = switch (random.nextInt(3)) {
                        case 0 -> WAIT;
                        case 1 -> IF;
                        default -> CHOICE;
                    };
                    final String data = CHOICE.equals(kind) ? "{\"answers\": [{}, {}]}"
                            : WAIT.equals(kind) ? "{\"millis\": 100}" : null;
                    final NewStep wanted = siblings.isEmpty() || random.nextBoolean() ? step(kind, data)
                            : new NewStep(kind, Optional.ofNullable(data), Optional.empty(),
                            Optional.of(siblings.getFirst()), Optional.empty(), Optional.empty(), Optional.empty(),
                            Optional.empty());
                    final Place in = place.isEmpty() ? null : new Place(place.substring(0, place.indexOf('/')),
                            place.substring(place.indexOf('/') + 1));
                    final ToolRunResult<AddedSteps> result = run(add(scene, in, after, wanted), scene);
                    final boolean firstAnchored = wanted.after().isPresent() && "start".equals(after);
                    final boolean tooDeep = in != null && depth(placeOf, place) > AddStepsTool.MOST_DEPTH;
                    if (firstAnchored || tooDeep) {
                        assertThat(result.failed()).as(context).isTrue();
                        assertThat(result.edits()).as(context).isEmpty();
                        continue;
                    }
                    assertThat(result.failed()).as(context + " " + (result.failed() ? result.failure() : ""))
                            .isFalse();
                    scene = result.applied().document(CutsceneApi.SCENE, ID);
                    final String id = result.requireOutput().added().getFirst().id();
                    siblings.add(after == null ? siblings.size() : "start".equals(after) ? 0
                            : siblings.indexOf(after) + 1, id);
                    placeOf.put(id, place);
                    final SceneStep made = scene.steps().stream().filter(step -> step.id().equals(id)).findFirst()
                            .orElseThrow(() -> new AssertionError(context + ": the new step " + id + " is not in "
                                    + result.edits() + ", answer " + result.requireOutput()));
                    final List<String> ways = AddStepsTool.waysOf(made, de.splatgames.parison.cutscene.step.KnownSteps
                            .of(() -> List.copyOf(CoreStepKinds.all())));
                    if (ways != null) {
                        ways.forEach(way -> children.put(id + "/" + way, new ArrayList<>()));
                    }
                } else if (roll < 9) {
                    final List<String> all = ids(scene);
                    final String pick = all.get(random.nextInt(all.size()));
                    final List<String> siblings = children.get(placeOf.get(pick));
                    final List<String> others = new ArrayList<>(siblings);
                    others.remove(pick);
                    final String after = others.isEmpty() || random.nextBoolean() ? null
                            : others.get(random.nextInt(others.size()));
                    final ToolRunResult<ChangedScene> result = run(SceneAgents.SCENE_STEPS_MOVE, new MoveStep(ID,
                            SceneVersions.of(scene), pick, Optional.ofNullable(after)), scene);
                    if (result.failed()) {
                        assertThat(result.edits()).as(context).isEmpty();
                        continue;
                    }
                    siblings.remove(pick);
                    siblings.add(after == null ? 0 : siblings.indexOf(after) + 1, pick);
                    scene = result.applied().document(CutsceneApi.SCENE, ID);
                } else {
                    final List<String> leaves = ids(scene).stream().filter(id -> children.keySet().stream()
                            .noneMatch(place -> place.startsWith(id + "/") && !children.get(place).isEmpty()))
                            .toList();
                    final String pick = leaves.get(random.nextInt(leaves.size()));
                    final ToolRunResult<ChangedScene> result = run(SceneAgents.SCENE_STEPS_REMOVE,
                            new RemoveSteps(ID, SceneVersions.of(scene), List.of(pick)), scene);
                    if (result.failed()) {
                        assertThat(result.edits()).as(context).isEmpty();
                        continue;
                    }
                    children.get(placeOf.remove(pick)).remove(pick);
                    children.keySet().removeIf(place -> place.startsWith(pick + "/"));
                    scene = result.applied().document(CutsceneApi.SCENE, ID);
                }
                final Scene now = scene;
                assertThat(ids(now)).as(context).hasSize(placeOf.size());
                children.forEach((place, siblings) -> assertThat(now.steps().stream()
                        .filter(step -> step.inside().map(in -> in.step() + "/" + in.outcome()).orElse("")
                                .equals(place)).map(SceneStep::id).toList()).as(context + " in " + place)
                        .isEqualTo(siblings));
                valid(scene, context);
            }
        }
    }

    /**
     * Checks what holds for every scene the tools write.
     *
     * @param scene   the scene
     * @param context what the assertion says
     */
    private void valid(@NotNull final Scene scene, @NotNull final String context) {
        final List<String> order = ids(scene);
        for (final SceneStep step : scene.steps()) {
            step.inside().ifPresent(in -> {
                final SceneStep holder = scene.steps().stream().filter(each -> each.id().equals(in.step()))
                        .findFirst().orElseThrow(() -> new AssertionError(context + ": holder gone of " + step.id()));
                assertThat(AddStepsTool.waysOf(holder, de.splatgames.parison.cutscene.step.KnownSteps.of(
                        () -> List.copyOf(CoreStepKinds.all())))).as(context).contains(in.outcome());
                assertThat(AddStepsTool.depthOf(scene.steps(), in)).as(context)
                        .isLessThanOrEqualTo(AddStepsTool.MOST_DEPTH);
            });
            step.start().with().or(() -> step.start().after()).ifPresent(anchor -> {
                assertThat(order.indexOf(anchor)).as(context + ": " + step.id()).isBetween(0,
                        order.indexOf(step.id()) - 1);
            });
        }
        final FoundScenes found = run(SceneAgents.SCENES_READ, new ReadScenes(Optional.of(ID)), scene)
                .requireOutput();
        assertThat(found.scene().orElseThrow().problems()).as(context)
                .noneMatch(problem -> problem.code().equals("no-place")
                        || problem.code().equals("module-cannot-read"));
    }

    /**
     * Returns how deep a model place lies.
     *
     * @param placeOf the place of each step
     * @param place   the place key
     * @return its depth
     */
    private static int depth(@NotNull final Map<String, String> placeOf, @NotNull final String place) {
        int depth = 0;
        String at = place;
        while (!at.isEmpty()) {
            depth++;
            at = placeOf.get(at.substring(0, at.indexOf('/')));
        }
        return depth;
    }

    /**
     * Builds the arguments of an add.
     *
     * @param scene the scene as read
     * @param in    the place, or {@code null}
     * @param after the sibling, {@code start}, or {@code null}
     * @param steps the steps
     * @return the arguments
     */
    @NotNull
    private static AddSteps add(@NotNull final Scene scene, @Nullable final Place in, @Nullable final String after,
                                @NotNull final NewStep... steps) {
        return new AddSteps(ID, SceneVersions.of(scene), Optional.ofNullable(in), Optional.ofNullable(after),
                List.of(steps));
    }

    /**
     * Builds a new step with only a kind and data.
     *
     * @param kind the kind
     * @param data the data, or {@code null}
     * @return the step
     */
    @NotNull
    private static NewStep step(@NotNull final String kind, @Nullable final String data) {
        return new NewStep(kind, Optional.ofNullable(data), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Runs the add tool.
     *
     * @param input the arguments
     * @param scene the scene of the project
     * @return the result
     */
    @NotNull
    private ToolRunResult<AddedSteps> run(@NotNull final AddSteps input, @NotNull final Scene scene) {
        return run(SceneAgents.SCENE_STEPS_ADD, input, scene);
    }

    /**
     * Runs a tool in a project that holds the scene.
     *
     * @param ref   the tool
     * @param input the input
     * @param scene the scene
     * @param <I>   the input
     * @param <O>   the output
     * @return the result
     */
    @NotNull
    private <I extends Record, O extends Record> ToolRunResult<O> run(@NotNull final ToolRef<I, O> ref,
                                                                      @NotNull final I input,
                                                                      @NotNull final Scene scene) {
        return run(ref, input, scene, List.copyOf(CoreStepKinds.all()));
    }

    /**
     * Runs a tool in a project that holds the scene and knows the kinds of steps given.
     *
     * @param ref   the tool
     * @param input the input
     * @param scene the scene
     * @param kinds the kinds of steps the project knows
     * @param <I>   the input
     * @param <O>   the output
     * @return the result
     */
    @NotNull
    private <I extends Record, O extends Record> ToolRunResult<O> run(@NotNull final ToolRef<I, O> ref,
                                                                      @NotNull final I input,
                                                                      @NotNull final Scene scene,
                                                                      @NotNull final List<StepKind> kinds) {
        final List<StepKind> known = List.copyOf(kinds);
        final Services services = Services.of(ServiceCall.of("p1", new ServiceCaller("person-1",
                        ModuleId.of("core.cutscene")), ProjectDocuments.none()),
                List.of(ServiceDefinition.of(CutsceneApi.KINDS, "1.0", call -> () -> known)));
        return this.tester.tool(ref).documents(new ProjectDocument<>(CutsceneApi.SCENE, ID, "Scene", scene))
                .services(services).call(input);
    }

    /**
     * Builds a wait of the scene itself.
     *
     * @param id the id
     * @return the step
     */
    @NotNull
    private static SceneStep wait(@NotNull final String id) {
        return wait(id, null);
    }

    /**
     * Builds a wait in a place.
     *
     * @param id the id
     * @param in the place, or {@code null}
     * @return the step
     */
    @NotNull
    private static SceneStep wait(@NotNull final String id, @Nullable final Inside in) {
        return SceneStep.builder(id, CoreSteps.WAIT.step(new Wait(100))).inside(in).build();
    }

    /**
     * Builds a memory of the scene itself.
     *
     * @param id the id
     * @return the step
     */
    @NotNull
    private static SceneStep memory(@NotNull final String id) {
        return SceneStep.builder(id, CoreSteps.MEMORY.step(memoryData())).build();
    }

    /**
     * Returns the fields of a memory.
     *
     * @return the fields
     */
    @NotNull
    private static de.splatgames.parison.cutscene.api.core.Memory memoryData() {
        return new de.splatgames.parison.cutscene.api.core.Memory(Optional.empty(), Optional.empty(), Optional.empty(),
                Map.of(), Map.of(), Map.of());
    }

    /**
     * Builds a scene of waits.
     *
     * @param ids the ids
     * @return the scene
     */
    @NotNull
    private static Scene scene(@NotNull final String... ids) {
        return Scene.builder("k").steps(java.util.Arrays.stream(ids).map(AddStepsToolTest::wait).toList()).build();
    }

    /**
     * Lists the ids of the steps.
     *
     * @param scene the scene
     * @return the ids in order
     */
    @NotNull
    private static List<String> ids(@NotNull final Scene scene) {
        return scene.steps().stream().map(SceneStep::id).toList();
    }

    /**
     * The data of a bow, a step another module adds.
     *
     * @param who   who bows
     * @param depth how deep
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Bow(@NotNull String who, @NotNull Optional<Long> depth) {
    }
}
