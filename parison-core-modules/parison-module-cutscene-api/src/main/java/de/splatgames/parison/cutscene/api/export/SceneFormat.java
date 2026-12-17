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

package de.splatgames.parison.cutscene.api.export;

import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Writes scenes for an engine.
 *
 * <p>An export says what its engine can play ({@link #target()}) and writes that ({@link #write(Object) write}).
 * Parison refuses every scene that needs more and names the steps, so the format never meets a step it did not name:
 *
 * {@snippet lang=java id=acmeSceneFormat :
 * public final class AcmeSceneFormat implements SceneFormat {
 *
 *     public AcmeSceneFormat() {
 *     }
 *
 *     @NotNull
 *     @Override
 *     public SceneTarget target() {
 *         return SceneTarget.of("acme", LocalizedText.of("Acme Engine"))
 *                 .plays(CoreSteps.WALK, CoreSteps.LINE, CoreSteps.CHOICE, CoreSteps.WAIT, CoreSteps.CHANGE,
 *                         CoreSteps.END, GiveItem.TYPE, CoinToss.TYPE)
 *                 .maxAnswers(3)
 *                 .effects(Effect.FLAG)
 *                 .needsCells()
 *                 .supports(SceneFeature.ANSWER_CHANGES, SceneFeature.START_PLACES)
 *                 .leavesOut(SceneFeature.TRIGGER, LocalizedText.of("Start the scene from your own code"))
 *                 .leavesOut(SceneFeature.START_BY_DAY, LocalizedText.of("They start where your game has them"))
 *                 .leavesOut(SceneFeature.EXPRESSION, LocalizedText.of("Acme draws one face per character"))
 *                 .leavesOut(SceneFeature.PACE, LocalizedText.of("Everybody walks at one pace"))
 *                 .build();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public FileSet write(@NotNull final ExportedScene scene) {
 *         final StringBuilder out = new StringBuilder();
 *         command(out, "scene", scene.key());
 *         scene.cast().forEach(member -> member.start().flatMap(ExportedSpot::cell).ifPresent(cell ->
 *                 command(out, "actor", member.key(), cell.x(), cell.y())));
 *         steps(out, scene.steps());
 *         return FileSet.builder().text(scene.key() + ".acs", out.toString()).build();
 *     }
 *
 *     private static void steps(@NotNull final StringBuilder out, @NotNull final List<ExportedStep> steps) {
 *         for (final ExportedStep step : steps) {
 *             step.read(CoreSteps.WALK).ifPresent(walk -> step.spot(walk.to()).flatMap(ExportedSpot::cell)
 *                     .ifPresent(cell -> command(out, "walk", step.who(walk.who()).key(), cell.x(), cell.y())));
 *             step.read(CoreSteps.LINE).ifPresent(line -> command(out, "say",
 *                     line.speaker().map(speaker -> step.who(speaker).key()).orElse("-"), step.text().key()));
 *             step.read(CoreSteps.WAIT).ifPresent(wait -> command(out, "wait", wait.millis()));
 *             step.read(CoreSteps.CHANGE).ifPresent(change -> flags(out, step, step.changes()));
 *             step.read(CoreSteps.END).ifPresent(end -> command(out, "stop"));
 *             step.read(GiveItem.TYPE).ifPresent(give -> command(out, "give", step.who(give.who()).key(), give.item(),
 *                     give.count()));
 *             step.read(CoreSteps.CHOICE).ifPresent(choice -> outcomes(out, step, "choice"));
 *             step.read(CoinToss.TYPE).ifPresent(toss -> outcomes(out, step, "coin " + toss.winPercent()));
 *         }
 *     }
 *
 *     private static void outcomes(@NotNull final StringBuilder out, @NotNull final ExportedStep step,
 *                                  @NotNull final String begin) {
 *         command(out, begin);
 *         for (final ExportedOutcome outcome : step.outcomes()) {
 *             command(out, "case", outcome.text().map(ExportedText::key).orElse(outcome.id()));
 *             flags(out, step, outcome.changes());
 *             steps(out, outcome.steps());
 *         }
 *         command(out, "end");
 *     }
 *
 *     private static void flags(@NotNull final StringBuilder out, @NotNull final ExportedStep step,
 *                               @NotNull final List<SceneChange> changes) {
 *         for (final SceneChange change : changes) {
 *             change.as(SceneChange.WORLD).flatMap(effect -> effect.as(Effect.FLAG)).ifPresent(flag ->
 *                     command(out, "flag", step.keyOf(flag.flag()), flag.value()));
 *         }
 *     }
 *
 *     private static void command(@NotNull final StringBuilder out, @NotNull final Object... words) {
 *         for (int word = 0; word < words.length; word++) {
 *             out.append(word == 0 ? "" : " ").append(words[word]);
 *         }
 *         out.append('\n');
 *     }
 * }
 * }
 *
 * <p>{@link #write(Object) write} gets a step with others inside as one step with outcomes. Their steps come one after
 * the other in a flat file, so the file has to say where such a step begins and where it ends. Without that, two
 * choices in a row read like one choice with all the answers.
 *
 * <p>The module contributes the format to {@link de.splatgames.parison.cutscene.api.CutsceneApi#FORMATS}. The target
 * comes with it and is declared nowhere else.
 *
 * <p>A test keeps target and format together:
 * {@link de.splatgames.parison.cutscene.api.testing.SceneFormats#check SceneFormats.check} reports what the target
 * names and the format does not write.
 *
 * <p>Parison calls one instance from several threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.OverrideOnly
public interface SceneFormat extends ViewFormat<ExportedScene> {

    /**
     * Returns what the engine can play. Parison asks often, and while people write a scene, so a constant is the usual
     * answer.
     *
     * @return the target, always with the same content
     */
    @NotNull
    SceneTarget target();

    /**
     * Returns the name of the format.
     *
     * @return the target's
     */
    @NotNull
    @Override
    default String name() {
        return this.target().format();
    }

    /**
     * Returns what people see when they choose the format.
     *
     * @return the target's title
     */
    @NotNull
    @Override
    default String displayName() {
        return this.target().title().text();
    }

    /**
     * Returns the translations of {@link #displayName()}.
     *
     * @return those of the target's title
     */
    @NotNull
    @Unmodifiable
    @Override
    default Map<String, String> displayNameTranslations() {
        return this.target().title().translations();
    }

    /**
     * Refuses a scene that needs more than the target says. A format that refuses more asks this one first.
     *
     * @param scene the scene
     * @return what the engine cannot play, with the numbers of the steps, or empty
     */
    @NotNull
    @Override
    default Optional<FormatRefusal> refusal(@NotNull final ExportedScene scene) {
        return this.target().refusal(scene);
    }
}
