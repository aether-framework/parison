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
import de.splatgames.parison.cutscene.agent.SceneAgents.ChangedScene;
import de.splatgames.parison.cutscene.agent.SceneAgents.FoundScenes;
import de.splatgames.parison.cutscene.agent.SceneAgents.MoveStep;
import de.splatgames.parison.cutscene.agent.SceneAgents.ReadScenes;
import de.splatgames.parison.cutscene.agent.SceneAgents.RemoveSteps;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Flash;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The tools agents have for scenes: they read, refuse a version that is not the scene's, change only scenes the person
 * may see, and never leave a step pointing at one that is gone. A seeded run against a model of the order checks that
 * no change loses or invents a step.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneAgentsTest {

    /**
     * The id of the scene in the project.
     */
    private static final String ID = "0193b0a0-0000-7000-8000-00000000aaaa";

    /**
     * The tester of the module.
     */
    private final ModuleTester tester = ModuleTester.of(CutsceneModule.class);

    /**
     * A scene is listed with its version, and read with its steps and the problems the check finds.
     */
    @Test
    @DisplayName("scenes_read lists scenes and reads one with its problems")
    void reads() {
        final FoundScenes listed = read(Optional.empty(), scene("a", "b", "c")).requireOutput();
        assertThat(listed.scenes()).singleElement().satisfies(entry -> {
            assertThat(entry.id()).isEqualTo(ID);
            assertThat(entry.steps()).isEqualTo(3);
        });

        final Scene flashing = Scene.builder("k").steps(List.of(SceneStep.builder("f",
                CoreSteps.FLASH.step(new Flash(Optional.empty(), 1, 4))).length(300).build())).build();
        final SceneAgents.Opened opened = read(Optional.of(ID), flashing).requireOutput().scene().orElseThrow();
        assertThat(opened.steps()).extracting(SceneAgents.Line::id).containsExactly("f");
        assertThat(opened.problems()).isNotEmpty();
    }

    /**
     * A scene the person may not see is not there: the tools read and change nothing of it.
     */
    @Test
    @DisplayName("a scene outside the person's rights is not read and not changed")
    void rights() {
        final ToolRunResult<FoundScenes> read = run(SceneAgents.SCENES_READ, new ReadScenes(Optional.of(ID)),
                List.of());
        assertThat(read.failure()).contains("you may see");
        final ToolRunResult<ChangedScene> removed = run(SceneAgents.SCENE_STEPS_REMOVE,
                new RemoveSteps(ID, "0000", List.of("a")), List.of());
        assertThat(removed.failure()).contains("you may change");
        assertThat(removed.edits()).isEmpty();
    }

    /**
     * A version that is not the scene's is refused, and nothing is written.
     */
    @Test
    @DisplayName("a stale version is refused by every tool that changes a scene")
    void stale() {
        final Scene scene = scene("a", "b", "c");
        final String version = SceneVersions.of(scene);
        final Scene changed = scene.toBuilder().steps(List.of(step("a"), step("c"))).build();

        final ToolRunResult<ChangedScene> remove = run(SceneAgents.SCENE_STEPS_REMOVE,
                new RemoveSteps(ID, version, List.of("a")), List.of(document(changed)));
        final ToolRunResult<ChangedScene> move = run(SceneAgents.SCENE_STEPS_MOVE,
                new MoveStep(ID, version, "a", Optional.of("c")), List.of(document(changed)));

        assertThat(remove.failure()).contains("changed since you read it");
        assertThat(move.failure()).contains("changed since you read it");
        assertThat(remove.edits()).isEmpty();
        assertThat(move.edits()).isEmpty();
    }

    /**
     * The version read is accepted, the change is stored, and the version given back is the one of the stored scene.
     */
    @Test
    @DisplayName("a current version changes the scene and returns the new version")
    void current() {
        final Scene scene = scene("a", "b", "c");
        final ToolRunResult<ChangedScene> result = run(SceneAgents.SCENE_STEPS_MOVE,
                new MoveStep(ID, SceneVersions.of(scene), "a", Optional.of("c")), List.of(document(scene)));

        result.applied().assertStored();
        final Scene stored = result.applied().document(CutsceneApi.SCENE, ID);
        assertThat(ids(stored)).containsExactly("b", "c", "a");
        assertThat(result.requireOutput().version()).isEqualTo(SceneVersions.of(stored));
    }

    /**
     * A step that stays and refers to one that goes keeps the call from changing anything.
     */
    @Test
    @DisplayName("a step is not taken out while another step starts after it")
    void refersToStep() {
        final Scene scene = Scene.builder("k").steps(List.of(step("a"),
                SceneStep.builder("b", CoreSteps.WAIT.step(new Wait(100))).start(StepStart.after("a")).build()))
                .build();

        final ToolRunResult<ChangedScene> result = run(SceneAgents.SCENE_STEPS_REMOVE,
                new RemoveSteps(ID, SceneVersions.of(scene), List.of("a")), List.of(document(scene)));

        assertThat(result.failure()).contains("refers to the step a");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * A move that would let a step start with or after a step that then comes later changes nothing, whichever of the
     * two is moved.
     */
    @Test
    @DisplayName("a move that puts a step behind the step that starts with it is refused")
    void keepsStartsInOrder() {
        final Scene scene = Scene.builder("k").steps(List.of(step("a"),
                started("b", StepStart.with("a")), step("c"))).build();

        final ToolRunResult<ChangedScene> anchor = run(SceneAgents.SCENE_STEPS_MOVE,
                new MoveStep(ID, SceneVersions.of(scene), "a", Optional.of("b")), List.of(document(scene)));
        final ToolRunResult<ChangedScene> follower = run(SceneAgents.SCENE_STEPS_MOVE,
                new MoveStep(ID, SceneVersions.of(scene), "b", Optional.empty()), List.of(document(scene)));
        final ToolRunResult<ChangedScene> fine = run(SceneAgents.SCENE_STEPS_MOVE,
                new MoveStep(ID, SceneVersions.of(scene), "b", Optional.of("c")), List.of(document(scene)));

        assertThat(anchor.failure()).contains("starts with the step a");
        assertThat(anchor.edits()).isEmpty();
        assertThat(follower.failure()).contains("starts with the step a");
        assertThat(follower.edits()).isEmpty();
        final Scene moved = fine.applied().document(CutsceneApi.SCENE, ID);
        assertThat(ids(moved)).containsExactly("a", "c", "b");
        assertThat(moved.steps().get(2).start()).isEqualTo(StepStart.with("a"));
    }

    /**
     * A step is never moved after a step of another place, such as into an answer of a choice.
     */
    @Test
    @DisplayName("a move after a step of another place is refused")
    void staysInItsPlace() {
        final Scene scene = Scene.builder("k").steps(List.of(step("q"),
                step("x").toBuilder().inside(new Inside("q", "yes")).build(), step("y"))).build();

        final ToolRunResult<ChangedScene> result = run(SceneAgents.SCENE_STEPS_MOVE,
                new MoveStep(ID, SceneVersions.of(scene), "y", Optional.of("x")), List.of(document(scene)));

        assertThat(result.failure()).contains("another place");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Seeded moves in scenes whose steps start with or after others: a move either keeps every start that pointed
     * back still pointing back and agrees with a model of the order, or changes nothing.
     */
    @Test
    @DisplayName("seeded moves never let a start point to a later step")
    void seededStarts() {
        for (long seed = 1; seed <= 40; seed++) {
            final Random random = new Random(seed);
            final List<SceneStep> steps = new ArrayList<>();
            for (int index = 0; index < 6; index++) {
                final String id = String.valueOf((char) ('a' + index));
                if (index > 0 && random.nextInt(3) == 0) {
                    final String anchor = String.valueOf((char) ('a' + random.nextInt(index)));
                    steps.add(started(id, random.nextBoolean() ? StepStart.with(anchor)
                            : StepStart.after(anchor)));
                } else {
                    steps.add(step(id));
                }
            }
            Scene scene = Scene.builder("k").steps(steps).build();
            for (int turn = 0; turn < 12; turn++) {
                final List<String> model = new ArrayList<>(ids(scene));
                final String pick = model.get(random.nextInt(model.size()));
                final List<String> others = new ArrayList<>(model);
                others.remove(pick);
                final String after = random.nextBoolean() ? others.get(random.nextInt(others.size())) : null;
                final ToolRunResult<ChangedScene> result = run(SceneAgents.SCENE_STEPS_MOVE, new MoveStep(ID,
                        SceneVersions.of(scene), pick, Optional.ofNullable(after)), List.of(document(scene)));
                final String context = "seed " + seed + " turn " + turn + " move " + pick + " after " + after;
                if (result.failed()) {
                    assertThat(result.edits()).as(context).isEmpty();
                    continue;
                }
                model.remove(pick);
                model.add(after == null ? 0 : model.indexOf(after) + 1, pick);
                scene = result.applied().document(CutsceneApi.SCENE, ID);
                assertThat(ids(scene)).as(context).isEqualTo(model);
                final List<String> order = ids(scene);
                for (final SceneStep step : scene.steps()) {
                    step.start().with().or(() -> step.start().after()).ifPresent(anchor -> assertThat(
                            order.indexOf(anchor)).as(context + ": " + step.id()).isLessThan(
                            order.indexOf(step.id())));
                }
            }
        }
    }

    /**
     * Seeded changes against a model: the steps after any run are exactly what the model holds, and no tool writes
     * more than the order of the steps it was given.
     */
    @Test
    @DisplayName("seeded moves and removals agree with a model of the order")
    void model() {
        for (long seed = 1; seed <= 25; seed++) {
            final Random random = new Random(seed);
            final List<String> model = new ArrayList<>(List.of("a", "b", "c", "d", "e", "f"));
            Scene scene = scene(model.toArray(String[]::new));
            for (int turn = 0; turn < 12 && model.size() > 1; turn++) {
                final String pick = model.get(random.nextInt(model.size()));
                final ToolRunResult<ChangedScene> result;
                if (random.nextInt(4) == 0) {
                    result = run(SceneAgents.SCENE_STEPS_REMOVE, new RemoveSteps(ID, SceneVersions.of(scene),
                            List.of(pick)), List.of(document(scene)));
                    model.remove(pick);
                } else {
                    final List<String> others = new ArrayList<>(model);
                    others.remove(pick);
                    final String after = random.nextBoolean() ? others.get(random.nextInt(others.size())) : null;
                    result = run(SceneAgents.SCENE_STEPS_MOVE, new MoveStep(ID, SceneVersions.of(scene), pick,
                            Optional.ofNullable(after)), List.of(document(scene)));
                    model.remove(pick);
                    model.add(after == null ? 0 : model.indexOf(after) + 1, pick);
                }
                scene = result.applied().document(CutsceneApi.SCENE, ID);
                assertThat(ids(scene)).as("seed " + seed + " turn " + turn).isEqualTo(model);
                assertThat(result.requireOutput().version()).isEqualTo(SceneVersions.of(scene));
            }
        }
    }

    /**
     * Reads with the tool.
     *
     * @param id    the scene asked for
     * @param scene the scene of the project
     * @return the result
     */
    @NotNull
    private ToolRunResult<FoundScenes> read(@NotNull final Optional<String> id, @NotNull final Scene scene) {
        return run(SceneAgents.SCENES_READ, new ReadScenes(id), List.of(document(scene)));
    }

    /**
     * Runs a tool in a project that holds the given documents.
     *
     * @param ref       the tool
     * @param input     the input
     * @param documents the scenes the person may see
     * @param <I>       the input
     * @param <O>       the output
     * @return the result
     */
    @NotNull
    private <I extends Record, O extends Record> ToolRunResult<O> run(
            @NotNull final de.splatgames.parison.module.api.tool.ToolRef<I, O> ref, @NotNull final I input,
            @NotNull final List<ProjectDocument<Scene>> documents) {
        final Services services = Services.of(ServiceCall.of("p1", new ServiceCaller("person-1",
                        ModuleId.of("core.cutscene")), ProjectDocuments.none()),
                List.of(ServiceDefinition.of(CutsceneApi.KINDS, "1.0",
                        call -> () -> List.copyOf(CoreStepKinds.all()))));
        return this.tester.tool(ref).documents(documents.toArray(ProjectDocument[]::new)).services(services)
                .call(input);
    }

    /**
     * Wraps a scene as the document of the project.
     *
     * @param scene the scene
     * @return the document
     */
    @NotNull
    private static ProjectDocument<Scene> document(@NotNull final Scene scene) {
        return new ProjectDocument<>(CutsceneApi.SCENE, ID, "Scene", scene);
    }

    /**
     * Builds a scene of waits with the ids given.
     *
     * @param ids the ids of the steps
     * @return the scene
     */
    @NotNull
    private static Scene scene(@NotNull final String... ids) {
        return Scene.builder("k").steps(java.util.Arrays.stream(ids).map(SceneAgentsTest::step).toList()).build();
    }

    /**
     * Builds a wait.
     *
     * @param id the id of the step
     * @return the step
     */
    @NotNull
    private static SceneStep step(@NotNull final String id) {
        return SceneStep.builder(id, CoreSteps.WAIT.step(new Wait(100))).build();
    }

    /**
     * Builds a wait that starts in another way than in turn.
     *
     * @param id    the id of the step
     * @param start when it starts
     * @return the step
     */
    @NotNull
    private static SceneStep started(@NotNull final String id, @NotNull final StepStart start) {
        return SceneStep.builder(id, CoreSteps.WAIT.step(new Wait(100))).start(start).build();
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
}
