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

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.ExportedStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.CutsceneFields;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;

/**
 * Why the open format refuses a scene. It writes everything else as stored and reports it, so it refuses only what
 * no engine could play: a line nobody in the cast says, and a step without its place.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OpenSceneRefusal {

    /**
     * How many steps a reason names.
     */
    private static final int MAX_NAMED = 10;

    /**
     * Not instantiable.
     */
    private OpenSceneRefusal() {
    }

    /**
     * Returns why the open format refuses a scene, looking at the steps in the tree and the lost ones alike.
     *
     * @param scene the scene
     * @param kinds the kinds of steps there are
     * @return the reason in English, German and Japanese, naming the steps; empty if the scene can be written
     */
    @NotNull
    static Optional<FormatRefusal> of(@NotNull final ExportedScene scene, @NotNull final KnownSteps kinds) {
        final SortedSet<String> nobody = new TreeSet<>();
        final SortedSet<String> nowhere = new TreeSet<>();
        final List<ExportedStep> steps = refused(scene, kinds, nobody, nowhere);
        if (steps.isEmpty()) {
            return Optional.empty();
        }
        final StringBuilder english = new StringBuilder("The open format cannot write this scene: ");
        final StringBuilder german = new StringBuilder("Das offene Format kann diese Szene nicht schreiben: ");
        final StringBuilder japanese = new StringBuilder("オープン形式ではこのシーンを書き出せません：");
        if (!nobody.isEmpty()) {
            english.append("a line has nobody in the cast who says it").append(steps(nobody, " (steps ", ")"));
            german.append("eine Zeile hat niemanden in der Besetzung, der sie sagt")
                    .append(steps(nobody, " (Schritte ", ")"));
            japanese.append("セリフを話す人がキャストにいません").append(steps(nobody, "（ステップ", "）"));
        }
        if (!nowhere.isEmpty()) {
            final boolean both = !nobody.isEmpty();
            english.append(both ? "; " : "").append("a step has no place").append(steps(nowhere, " (steps ", ")"));
            german.append(both ? "; " : "").append("ein Schritt hat keinen Ort")
                    .append(steps(nowhere, " (Schritte ", ")"));
            japanese.append(both ? "、" : "").append("ステップに場所がありません").append(steps(nowhere, "（ステップ", "）"));
        }
        return Optional.of(FormatRefusal.of(LocalizedText.of(english.append('.').toString(),
                Map.of("de", german.append('.').toString(), "ja", japanese.append('。').toString()))));
    }

    /**
     * Returns the ids of the steps the open format refuses, in the order the scene lists them, the lost ones last.
     *
     * @param scene the scene
     * @param kinds the kinds of steps there are
     * @return the ids; empty when it writes the scene
     */
    @NotNull
    static List<String> stepIds(@NotNull final ExportedScene scene, @NotNull final KnownSteps kinds) {
        return refused(scene, kinds, new TreeSet<>(), new TreeSet<>()).stream().map(ExportedStep::id).distinct()
                .toList();
    }

    /**
     * Finds the steps the open format refuses.
     *
     * @param scene   the scene
     * @param kinds   the kinds of steps there are
     * @param nobody  filled with the lines nobody in the cast says
     * @param nowhere filled with the steps without their place
     * @return the refused steps in the order the scene lists them, the lost ones last
     */
    @NotNull
    private static List<ExportedStep> refused(@NotNull final ExportedScene scene, @NotNull final KnownSteps kinds,
                                              @NotNull final SortedSet<String> nobody,
                                              @NotNull final SortedSet<String> nowhere) {
        final List<ExportedStep> steps = new ArrayList<>(scene.allSteps());
        steps.addAll(SceneExporter.lost(scene, kinds, scene.names()));
        final List<ExportedStep> refused = new ArrayList<>();
        for (final ExportedStep step : steps) {
            step.read(CoreSteps.LINE).ifPresent(line -> {
                if (line.speaker().flatMap(scene.scene()::cast).isEmpty()) {
                    nobody.add(step.id());
                    refused.add(step);
                }
            });
            if (needsPlace(step, kinds)) {
                nowhere.add(step.id());
                refused.add(step);
            }
        }
        return refused;
    }

    /**
     * Tells whether a step needs a place it does not have: a place field left empty, or a place on a map the project
     * does not know.
     *
     * @param step  the step
     * @param kinds the kinds of steps there are
     * @return {@code true} if it has no place
     */
    private static boolean needsPlace(@NotNull final ExportedStep step, @NotNull final KnownSteps kinds) {
        final Optional<ContributedPayload> payload = step.stored().payload();
        final Optional<StepKind> kind = payload.flatMap(kinds::kindOf);
        if (kind.isPresent() && kind.get().missing(payload.get()).stream()
                .anyMatch(field -> field.type().equals(CutsceneFields.SPOT))) {
            return true;
        }
        return step.changes().stream().flatMap(change -> change.as(SceneChange.PLACED).stream())
                .map(SceneChange.Placed::at)
                .anyMatch(at -> at.as(Spot.NEAR).isEmpty() && step.spot(at).isEmpty());
    }

    /**
     * Names steps, at most {@value #MAX_NAMED}.
     *
     * @param ids    the ids
     * @param before what comes before
     * @param after  what comes after
     * @return the steps
     */
    @NotNull
    private static String steps(@NotNull final SortedSet<String> ids, @NotNull final String before,
                                @NotNull final String after) {
        final List<String> named = ids.stream().limit(MAX_NAMED).toList();
        return before + String.join(", ", named) + (ids.size() > MAX_NAMED ? ", …" : "") + after;
    }
}
