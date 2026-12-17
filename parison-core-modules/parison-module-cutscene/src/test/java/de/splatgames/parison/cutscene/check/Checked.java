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

package de.splatgames.parison.cutscene.check;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Flash;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.step.Flashes;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.service.WorldService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;

/**
 * Runs the scene check on scenes written in a test, and writes what it finds as {@code "WARNING code /path"}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Checked {

    /**
     * The flag of the world.
     */
    @NotNull
    static final String FLAG = "0198d0c0-0000-7000-8000-000000000001";

    /**
     * A flag that was deleted.
     */
    @NotNull
    static final String DELETED_FLAG = "0198d0c0-0000-7000-8000-000000000009";

    /**
     * The variable of the world.
     */
    @NotNull
    static final String COINS = "0198d0c0-0000-7000-8000-000000000004";

    /**
     * A variable that was deleted.
     */
    @NotNull
    static final String DELETED_VARIABLE = "0198d0c0-0000-7000-8000-000000000008";

    /**
     * The module of the add-on steps.
     */
    @NotNull
    static final ModuleId ACME = ModuleId.of("acme.light");

    /**
     * How an add-on strobe is stored.
     */
    @NotNull
    static final StepType<Strobe> STROBE = StepType.of(PayloadType.of(ACME, "strobe"), 1, Strobe.class);

    /**
     * How an add-on script is stored.
     */
    @NotNull
    static final StepType<Script> SCRIPT = StepType.of(PayloadType.of(ACME, "script"), 1, Script.class);

    /**
     * The kinds of steps there are: the core ones, the strobe and the script.
     */
    @NotNull
    static final KnownSteps KINDS = KnownSteps.of(() -> Stream.concat(CoreStepKinds.all().stream(), Stream.of(
            StepKind.of(STROBE, LocalizedText.of("Strobe")).length(StepLength.millis(1_000))
                    .fields(FieldSchema.of(Field.of("times", LocalizedText.of("Times"), FieldType.INT).asMandatory(),
                            Field.of("area", LocalizedText.of("Area"), FieldType.FLOAT).asMandatory(),
                            Field.of("from", LocalizedText.of("From"), FieldType.COLOR).asMandatory(),
                            Field.of("to", LocalizedText.of("To"), FieldType.COLOR).asMandatory()))
                    .flashes(strobe -> Flashes.times(strobe.times(), strobe.area()).between(strobe.from(), strobe.to()))
                    .changesNothing(),
            StepKind.of(SCRIPT, LocalizedText.of("Script"))
                    .fields(FieldSchema.of(Field.of("name", LocalizedText.of("Name"), FieldType.TEXT).asMandatory()))
                    .changesUnknown(LocalizedText.of("Runs a script"))))
            .toList());

    /**
     * The world, with one flag and one variable.
     */
    @NotNull
    static final World WORLD = WorldService.of(new WorldSettings(Calendar.PLAIN,
            List.of(new FlagDeclaration(FLAG, "f", "", false)),
            List.of(new VariableDeclaration(COINS, "coins", VariableType.INTEGER, "", new IntegerValue(0))),
            List.of()), Extensions.none());

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Checked() {
    }

    /**
     * Checks a scene in a project with the character {@code mira}, the map {@code village} and its place
     * {@code well}.
     *
     * @param scene the scene
     * @return what the check found, in its order
     */
    @NotNull
    static List<String> check(@NotNull final Scene scene) {
        final List<Problem> found = new ArrayList<>();
        SceneCheck.check(new ProjectDocument<>(CutsceneApi.SCENE, "scene", "Scene", scene),
                new SceneCheck.Sources(KINDS, Optional.of(WORLD), Ground.NONE, Services.none(),
                        Set.of("mira")::contains, Optional.of(Set.of("village")::contains),
                        Optional.of(Set.of(LocationRef.of("village", "well"))::contains)), found::add);
        return found.stream().map(problem -> problem.severity() + " " + problem.code() + " "
                + problem.place().path()).toList();
    }

    /**
     * Returns only the findings with a code.
     *
     * @param scene the scene
     * @param codes the codes
     * @return what the check found with them
     */
    @NotNull
    static List<String> check(@NotNull final Scene scene, @NotNull final String... codes) {
        return check(scene).stream()
                .filter(found -> Stream.of(codes).anyMatch(code -> found.contains(" " + code + " ")))
                .toList();
    }

    /**
     * Checks a scene in a project without a world, where no timeline can be worked out, and returns only the findings
     * with a code.
     *
     * @param scene the scene
     * @param codes the codes
     * @return what the check found with them, as "severity code path"
     */
    @NotNull
    static List<String> checkWithoutWorld(@NotNull final Scene scene, @NotNull final String... codes) {
        final List<Problem> found = new ArrayList<>();
        SceneCheck.check(new ProjectDocument<>(CutsceneApi.SCENE, "scene", "Scene", scene),
                new SceneCheck.Sources(KINDS, Optional.empty(), Ground.NONE, Services.none(),
                        Set.of("mira")::contains, Optional.of(Set.of("village")::contains),
                        Optional.of(Set.of(LocationRef.of("village", "well"))::contains)), found::add);
        return found.stream().map(problem -> problem.severity() + " " + problem.code() + " "
                        + problem.place().path())
                .filter(line -> Stream.of(codes).anyMatch(code -> line.contains(" " + code + " "))).toList();
    }

    /**
     * Returns a scene of these steps.
     *
     * @param steps the steps
     * @return the scene
     */
    @NotNull
    static Scene scene(@NotNull final SceneStep... steps) {
        return Scene.builder("test").steps(List.of(steps)).build();
    }

    /**
     * Returns a core flash.
     *
     * @param id       its id
     * @param times    how often
     * @param strength how much of the picture
     * @param millis   how long it takes
     * @return the step
     */
    @NotNull
    static SceneStep.Builder flash(@NotNull final String id, final int times, final double strength,
                                   final int millis) {
        return SceneStep.builder(id, CoreSteps.FLASH.step(new Flash(Optional.empty(), strength, times)))
                .length(millis);
    }

    /**
     * Returns a strobe of the add-on, one second long.
     *
     * @param id    its id
     * @param times how often
     * @param from  one color
     * @param to    the other color
     * @return the step
     */
    @NotNull
    static SceneStep.Builder strobe(@NotNull final String id, final int times, @NotNull final String from,
                                    @NotNull final String to) {
        return SceneStep.builder(id, STROBE.step(new Strobe(times, 1, from, to)));
    }

    /**
     * Returns a wait.
     *
     * @param id     its id
     * @param millis how long
     * @return the step
     */
    @NotNull
    static SceneStep pause(@NotNull final String id, final int millis) {
        return SceneStep.builder(id, CoreSteps.WAIT.step(new Wait(millis))).build();
    }

    /**
     * What an add-on strobe stores.
     *
     * @param times how often it flashes
     * @param area  how much of the picture
     * @param from  one color
     * @param to    the other color
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Strobe(int times, double area, @NotNull String from, @NotNull String to) {
    }

    /**
     * What an add-on script stores.
     *
     * @param name the script
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Script(@NotNull String name) {
    }
}
