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

package de.splatgames.parison.examples.cutscene;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.export.ExportedOutcome;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.ExportedSpot;
import de.splatgames.parison.cutscene.api.export.ExportedStep;
import de.splatgames.parison.cutscene.api.export.ExportedText;
import de.splatgames.parison.cutscene.api.export.SceneFeature;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Writes a scene as a script of the Acme engine, one command per line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
// @start region="acmeSceneFormat"
public final class AcmeSceneFormat implements SceneFormat {

    /**
     * Creates the format.
     */
    public AcmeSceneFormat() {
    }

    /**
     * Returns what Acme can play. Parison refuses every scene that needs more and names the steps.
     *
     * @return the target
     */
    @NotNull
    @Override
    public SceneTarget target() {
        return SceneTarget.of("acme", LocalizedText.of("Acme Engine"))
                .plays(CoreSteps.WALK, CoreSteps.LINE, CoreSteps.CHOICE, CoreSteps.WAIT, CoreSteps.CHANGE,
                        CoreSteps.END, GiveItem.TYPE, CoinToss.TYPE)
                .maxAnswers(3)
                .effects(Effect.FLAG)
                .needsCells()
                .supports(SceneFeature.ANSWER_CHANGES, SceneFeature.START_PLACES)
                .leavesOut(SceneFeature.TRIGGER, LocalizedText.of("Start the scene from your own code"))
                .leavesOut(SceneFeature.START_BY_DAY, LocalizedText.of("They start where your game has them"))
                .leavesOut(SceneFeature.EXPRESSION, LocalizedText.of("Acme draws one face per character"))
                .leavesOut(SceneFeature.PACE, LocalizedText.of("Everybody walks at one pace"))
                .build();
    }

    /**
     * Writes the script.
     *
     * @param scene the scene
     * @return one file, named after the scene
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final ExportedScene scene) {
        final StringBuilder out = new StringBuilder();
        command(out, "scene", scene.key());
        scene.cast().forEach(member -> member.start().flatMap(ExportedSpot::cell).ifPresent(cell ->
                command(out, "actor", member.key(), cell.x(), cell.y())));
        steps(out, scene.steps());
        return FileSet.builder().text(scene.key() + ".acs", out.toString()).build();
    }

    /**
     * Writes steps one after the other.
     *
     * @param out   the script
     * @param steps the steps
     */
    private static void steps(@NotNull final StringBuilder out, @NotNull final List<ExportedStep> steps) {
        for (final ExportedStep step : steps) {
            step.read(CoreSteps.WALK).ifPresent(walk -> step.spot(walk.to()).flatMap(ExportedSpot::cell)
                    .ifPresent(cell -> command(out, "walk", step.who(walk.who()).key(), cell.x(), cell.y())));
            step.read(CoreSteps.LINE).ifPresent(line -> command(out, "say",
                    line.speaker().map(speaker -> step.who(speaker).key()).orElse("-"), step.text().key()));
            step.read(CoreSteps.WAIT).ifPresent(wait -> command(out, "wait", wait.millis()));
            step.read(CoreSteps.CHANGE).ifPresent(change -> flags(out, step, step.changes()));
            step.read(CoreSteps.END).ifPresent(end -> command(out, "stop"));
            step.read(GiveItem.TYPE).ifPresent(give -> command(out, "give", step.who(give.who()).key(), give.item(),
                    give.count()));
            step.read(CoreSteps.CHOICE).ifPresent(choice -> outcomes(out, step, "choice"));
            step.read(CoinToss.TYPE).ifPresent(toss -> outcomes(out, step, "coin " + toss.winPercent()));
        }
    }

    /**
     * Writes a step with others inside: how it begins, its outcomes, and where it ends.
     *
     * @param out   the script
     * @param step  the step
     * @param begin the first line
     */
    private static void outcomes(@NotNull final StringBuilder out, @NotNull final ExportedStep step,
                                 @NotNull final String begin) {
        command(out, begin);
        for (final ExportedOutcome outcome : step.outcomes()) {
            command(out, "case", outcome.text().map(ExportedText::key).orElse(outcome.id()));
            flags(out, step, outcome.changes());
            steps(out, outcome.steps());
        }
        command(out, "end");
    }

    /**
     * Writes the flags that change.
     *
     * @param out     the script
     * @param step    the step that changes them
     * @param changes the changes
     */
    private static void flags(@NotNull final StringBuilder out, @NotNull final ExportedStep step,
                              @NotNull final List<SceneChange> changes) {
        for (final SceneChange change : changes) {
            change.as(SceneChange.WORLD).flatMap(effect -> effect.as(Effect.FLAG)).ifPresent(flag ->
                    command(out, "flag", step.keyOf(flag.flag()), flag.value()));
        }
    }

    /**
     * Writes one line.
     *
     * @param out   the script
     * @param words the words of the line
     */
    private static void command(@NotNull final StringBuilder out, @NotNull final Object... words) {
        for (int word = 0; word < words.length; word++) {
            out.append(word == 0 ? "" : " ").append(words[word]);
        }
        out.append('\n');
    }
}
// @end
