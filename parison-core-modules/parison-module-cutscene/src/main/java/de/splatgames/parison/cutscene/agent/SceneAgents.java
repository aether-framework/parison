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

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolRef;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What the Cutscenes module offers agents: {@link #SCENES_READ} lists the scenes of a project and reads one with the
 * problems the check finds in it; {@link #SCENE_STEPS_REMOVE} and {@link #SCENE_STEPS_MOVE} change which steps a scene
 * has and in which order.
 *
 * <p>Every tool that changes a scene takes the version {@link #SCENES_READ} gave and refuses when the scene has
 * another version now, writing nothing. None of them writes a line of text: an agent that wants words in a scene
 * writes them through the Translation module's tools, and only the words a person gave it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneAgents {

    /**
     * Lists scenes, or reads one, {@code core.cutscene.scenes_read}.
     */
    @NotNull
    public static final ToolRef<ReadScenes, FoundScenes> SCENES_READ = ToolRef.of(CutsceneModule.ID, "scenes_read", 1,
            ReadScenes.class, FoundScenes.class);

    /**
     * Takes steps out of a scene, {@code core.cutscene.scene_steps_remove}.
     */
    @NotNull
    public static final ToolRef<RemoveSteps, ChangedScene> SCENE_STEPS_REMOVE = ToolRef.of(CutsceneModule.ID,
            "scene_steps_remove", 1, RemoveSteps.class, ChangedScene.class);

    /**
     * Adds steps of any kind at a place of a scene, {@code core.cutscene.scene_steps_add}.
     */
    @NotNull
    public static final ToolRef<AddSteps, AddedSteps> SCENE_STEPS_ADD = ToolRef.of(CutsceneModule.ID,
            "scene_steps_add", 1, AddSteps.class, AddedSteps.class);

    /**
     * Moves one step of a scene, {@code core.cutscene.scene_steps_move}.
     */
    @NotNull
    public static final ToolRef<MoveStep, ChangedScene> SCENE_STEPS_MOVE = ToolRef.of(CutsceneModule.ID,
            "scene_steps_move", 1, MoveStep.class, ChangedScene.class);

    /**
     * Not instantiable.
     */
    private SceneAgents() {
    }

    /**
     * What to read.
     *
     * @param scene the id of the scene to read; empty lists every scene
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadScenes(@NotNull @ToolField("The id of the scene to read; leave out to list every scene")
                             Optional<String> scene) {
    }

    /**
     * The scenes or the scene read.
     *
     * @param scenes the scenes of the project, when no scene was asked for
     * @param scene  the scene asked for
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record FoundScenes(@NotNull @ToolField("Every scene outside the trash; empty when one was asked for")
                              List<Listed> scenes,
                              @NotNull @ToolField("The scene asked for, with its steps and problems")
                              Optional<Opened> scene) {
    }

    /**
     * A scene in the list.
     *
     * @param id      the id of the scene
     * @param name    the name of its document
     * @param key     its export key
     * @param steps   how many steps it has
     * @param version its version, to give back to a tool that changes it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Listed(@NotNull @ToolField("The id of the scene") String id,
                         @NotNull @ToolField("The name of its document") String name,
                         @NotNull @ToolField("Its export key") String key,
                         @ToolField("How many steps it has") int steps,
                         @NotNull @ToolField("Its version, to give back to a tool that changes it") String version) {
    }

    /**
     * A scene read.
     *
     * @param id       the id of the scene
     * @param name     the name of its document
     * @param version  its version, to give back to a tool that changes it
     * @param cast     the ids of the people in its cast
     * @param steps    its steps in the order they are stored
     * @param problems what the check finds in it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Opened(@NotNull @ToolField("The id of the scene") String id,
                         @NotNull @ToolField("The name of its document") String name,
                         @NotNull @ToolField("Its version, to give back to a tool that changes it") String version,
                         @NotNull @ToolField("The ids of the characters in its cast") List<String> cast,
                         @NotNull @ToolField("Its steps in the order they are stored") List<Line> steps,
                         @NotNull @ToolField("What the check finds in it") List<Found> problems) {
    }

    /**
     * One step of a scene.
     *
     * @param id     the id of the step
     * @param kind   the id of its kind
     * @param length the length in milliseconds when the step has one of its own
     * @param note   the author's note on the step
     * @param in     the step and outcome it lies in, absent for the scene itself
     * @param with   the step it starts with, if it starts with one
     * @param after  the step whose end it waits for, if it waits for one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Line(@NotNull @ToolField("The id of the step") String id,
                       @NotNull @ToolField("The id of its kind") String kind,
                       @NotNull @ToolField("Its own length in milliseconds") Optional<Integer> length,
                       @NotNull @ToolField("The author's note on the step") Optional<String> note,
                       @NotNull @ToolField("The step and outcome it lies in, such as an answer of a choice; absent "
                               + "for a step of the scene itself") Optional<Place> in,
                       @NotNull @ToolField("The step it starts with; absent when it waits for the steps before it")
                       Optional<String> with,
                       @NotNull @ToolField("The step whose end it waits for; absent when it waits for the steps "
                               + "before it") Optional<String> after) {
    }

    /**
     * A place in a scene that steps lie in: one outcome of a step, such as an answer of a choice, the then or else of
     * a condition, or the inside of a memory.
     *
     * @param step    the id of the step
     * @param outcome the id of the outcome
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Place(@NotNull @ToolField(value = "The id of the step", maxLength = 36) String step,
                        @NotNull @ToolField(value = "The id of the outcome: an answer's id for a choice, then or else "
                                + "for a condition, inside for a memory", maxLength = 36) String outcome) {
    }

    /**
     * One problem the check found.
     *
     * @param code     what kind of problem it is
     * @param severity {@code error} or {@code warning}
     * @param message  what is wrong, in English
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(@NotNull @ToolField("What kind of problem it is") String code,
                        @NotNull @ToolField("error or warning") String severity,
                        @NotNull @ToolField("What is wrong, in English") String message) {
    }

    /**
     * Which steps to take out.
     *
     * @param scene   the id of the scene
     * @param version the version read
     * @param steps   the ids of the steps
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RemoveSteps(@NotNull @ToolField("The id of the scene") String scene,
                              @NotNull @ToolField("The version scenes_read gave for this scene") String version,
                              @NotNull @ToolField(value = "The ids of the steps to take out", maxItems = 100)
                              List<String> steps) {
    }

    /**
     * Which step to move and where.
     *
     * @param scene   the id of the scene
     * @param version the version read
     * @param step    the id of the step to move
     * @param after   the id of the step it follows in the order; empty puts it first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record MoveStep(@NotNull @ToolField("The id of the scene") String scene,
                           @NotNull @ToolField("The version scenes_read gave for this scene") String version,
                           @NotNull @ToolField("The id of the step to move") String step,
                           @NotNull @ToolField("The id of the step it follows; leave out to put it first")
                           Optional<String> after) {
    }

    /**
     * The arguments of {@code scene_steps_add}.
     *
     * @param scene   the id of the scene
     * @param version the version {@code scenes_read} gave
     * @param in      the place the steps come into, absent for the scene itself
     * @param after   the step they follow in that place, {@code start} for the first place, absent for the last
     * @param steps   the steps in the order they come
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record AddSteps(@NotNull @ToolField("The id of the scene") String scene,
                           @NotNull @ToolField("The version scenes_read gave for this scene") String version,
                           @NotNull @ToolField("The step and outcome to add them in, such as an answer of a choice; "
                                   + "leave out to add them to the scene itself") Optional<Place> in,
                           @NotNull @ToolField(value = "The id of the step in that place they follow, or start to put "
                                   + "them first; leave out to add them at the end of the place", maxLength = 36)
                           Optional<String> after,
                           @NotNull @ToolField(value = "The steps to add, in the order they come, at most 50",
                                   maxItems = 50) List<NewStep> steps) {
    }

    /**
     * One step to add.
     *
     * @param kind   the id of the step's kind
     * @param data   the fields of the step as a JSON object
     * @param with   the step it starts with
     * @param after  the step whose end it waits for
     * @param delay  milliseconds it waits beyond that
     * @param length its own length in milliseconds
     * @param holds  whether it keeps what it shows once it is over
     * @param note   the author's note
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NewStep(@NotNull @ToolField(value = "The id of the step's kind, such as core.cutscene:line, "
                                  + "core.cutscene:choice, core.cutscene:walk or core.cutscene:wait; an unknown id is "
                                  + "answered with every kind there is", maxLength = 200) String kind,
                          @NotNull @ToolField(value = "The fields of the step as a JSON object, as its form has "
                                  + "them, such as {\"speaker\": \"<cast id>\"} for a line or {\"answers\": [{}, {}]} "
                                  + "for a choice (an answer without an id gets one); leave out to fill them in later. "
                                  + "A field the form lacks or a value of the wrong type is refused, and the answer "
                                  + "lists the form. Texts are not fields: write them with document_texts_change",
                                  maxLength = 20_000)
                          Optional<String> data,
                          @NotNull @ToolField(value = "The id of a step it starts together with, or previous for the "
                                  + "step added before it in this call; that step must come before it in the same "
                                  + "place", maxLength = 36) Optional<String> with,
                          @NotNull @ToolField(value = "The id of a step whose end it waits for, or previous for the "
                                  + "step added before it in this call; that step must come before it in the same "
                                  + "place", maxLength = 36) Optional<String> after,
                          @NotNull @ToolField(value = "Milliseconds it waits beyond its start with or after a step",
                                  min = 0, max = 600_000) Optional<Integer> delay,
                          @NotNull @ToolField(value = "Its own length in milliseconds, for a kind that lets the author "
                                  + "set one", min = 0, max = 3_600_000) Optional<Integer> length,
                          @NotNull @ToolField("Whether what it shows stays once it is over; it does unless this is "
                                  + "false") Optional<Boolean> holds,
                          @NotNull @ToolField(value = "The author's note on the step", maxLength = 2_000)
                          Optional<String> note) {
    }

    /**
     * The answer of {@code scene_steps_add}.
     *
     * @param version the version of the scene once the change is stored
     * @param steps   how many steps the scene has then
     * @param added   the steps added, in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record AddedSteps(@NotNull @ToolField("The version of the scene once the change is stored; if the answer "
                                     + "says the change was kept as a suggestion, the scene keeps the version you "
                                     + "read") String version,
                             @ToolField("How many steps the scene has once the change is stored") int steps,
                             @NotNull @ToolField("The steps added, in the order they come") List<AddedStep> added) {
    }

    /**
     * One step that was added.
     *
     * @param id      its new id
     * @param kind    the id of its kind
     * @param texts   the names of its texts for {@code document_texts_change}
     * @param missing the fields it still needs
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record AddedStep(@NotNull @ToolField("Its new id") String id,
                            @NotNull @ToolField("The id of its kind") String kind,
                            @NotNull @ToolField("The names of its texts, such as step.<id>.text; write them with "
                                    + "document_texts_change on the scene") List<String> texts,
                            @NotNull @ToolField("The fields it still needs before the scene can play it; the check "
                                    + "names them as problems until they are set") List<String> missing) {
    }

    /**
     * What a change made.
     *
     * @param version the version of the scene once the change is stored; give it to the next change. When the host
     *                keeps the change as a suggestion instead, which it says beside this answer, the scene keeps the
     *                version that was read
     * @param steps   how many steps the scene has once the change is stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ChangedScene(@NotNull @ToolField("The version of the scene once the change is stored; if the answer "
                                       + "says the change was kept as a suggestion, the scene keeps the version you "
                                       + "read") String version,
                               @ToolField("How many steps the scene has once the change is stored") int steps) {
    }
}
