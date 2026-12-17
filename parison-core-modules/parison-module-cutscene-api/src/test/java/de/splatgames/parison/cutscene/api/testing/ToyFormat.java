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

package de.splatgames.parison.cutscene.api.testing;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.export.ExportedOutcome;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.ExportedSpot;
import de.splatgames.parison.cutscene.api.export.ExportedStep;
import de.splatgames.parison.cutscene.api.export.ExportedText;
import de.splatgames.parison.cutscene.api.export.SceneFeature;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * An export that writes whatever its target names, except what a test tells it to forget.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public class ToyFormat implements SceneFormat {

    /**
     * A step of a module.
     */
    static final StepType<Dance> DANCE = StepType.of(PayloadType.of(
            ModuleId.of("toy.steps"), "dance"), 1, Dance.class);

    /**
     * A step of a module with others inside.
     */
    static final StepType<Spin> SPIN = StepType.of(PayloadType.of(
            ModuleId.of("toy.steps"), "spin"), 1, Spin.class);

    /**
     * A step of a module with a field only the module knows.
     */
    static final StepType<Song> SONG = StepType.of(PayloadType.of(
            ModuleId.of("toy.steps"), "song"), 1, Song.class);

    /**
     * The kinds whose data is written as it is stored.
     */
    private static final List<StepType<?>> LATER = List.of(CoreSteps.PLACE, CoreSteps.LEAVE, CoreSteps.TURN,
            CoreSteps.ACT, CoreSteps.IF, CoreSteps.MEMORY, CoreSteps.CAMERA, CoreSteps.SHAKE, CoreSteps.FADE,
            CoreSteps.FLASH, CoreSteps.BARS, CoreSteps.SOUND_START, CoreSteps.SOUND_FADE, CoreSteps.SOUND_STOP,
            CoreSteps.GO_TO_MAP);

    /**
     * The kinds of all of them.
     */
    static final List<StepKind> KINDS = List.of(
            StepKind.of(DANCE, LocalizedText.of("Dance")).fields(FieldSchema.of(
                    Field.of("turns", LocalizedText.of("Turns"), FieldType.INT).asMandatory(),
                    Field.of("style", LocalizedText.of("Style"), FieldType.TEXT))).changesNothing(),
            StepKind.of(SPIN, LocalizedText.of("Spin a bottle")).fields(FieldSchema.of(
                    Field.of("strength", LocalizedText.of("Strength"), FieldType.INT).asMandatory()))
                    .texts(spin -> List.of(TextSlot.builder("hit").build()))
                    .outcomes(spin -> List.of(Outcome.of("hit").text("hit"), Outcome.of("miss"))),
            StepKind.of(SONG, LocalizedText.of("Sing")).fields(FieldSchema.of(
                    Field.of("tune", LocalizedText.of("Tune"), FieldType.custom("toy.steps/tune"))
                            .asMandatory())).changesNothing());

    private final SceneTarget target;

    private final Set<Object> forgets;

    /**
     * Creates a format.
     *
     * @param target  the target
     * @param forgets features, kinds of steps and names of values it does not write
     */
    ToyFormat(@NotNull final SceneTarget target, @NotNull final Object... forgets) {
        this.target = target;
        this.forgets = Set.of(forgets);
    }

    /**
     * Returns a target that plays and supports everything.
     *
     * @return the builder
     */
    @NotNull
    static SceneTarget.Builder everything() {
        return SceneTarget.of("toy", LocalizedText.of("Toy"))
                .plays(CoreSteps.WALK, CoreSteps.LINE, CoreSteps.CHOICE, CoreSteps.WAIT, CoreSteps.CHANGE,
                        CoreSteps.END, DANCE)
                .effects(Effect.FLAG, Effect.VARIABLE, Effect.INPUT, Effect.TIME, Effect.FACT)
                .supports(SceneFeature.values());
    }

    /**
     * Returns the target.
     *
     * @return the target
     */
    @NotNull
    @Override
    public SceneTarget target() {
        return this.target;
    }

    /**
     * Writes the scene.
     *
     * @param exported the scene
     * @return the files
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final ExportedScene exported) {
        final StringBuilder out = new StringBuilder();
        final Scene scene = exported.scene();
        this.line(out, SceneFeature.TRIGGER, scene.trigger().once(false));
        this.line(out, SceneFeature.ONCE, scene.trigger().isOnce());
        this.line(out, SceneFeature.ANOTHER_TIME, scene.world());
        this.line(out, SceneFeature.NO_SKIP, scene.isSkippable());
        this.line(out, SceneFeature.FIGURE_LAYER, scene.depth());
        exported.cast().forEach(member -> {
            this.line(out, SceneFeature.LOOK, member.stored().look());
            this.line(out, SceneFeature.AFTERWARD, member.stored().goesBack());
            this.line(out, SceneFeature.START_PLACES, member.start().map(ExportedSpot::x));
            this.line(out, SceneFeature.START_BY_DAY, member.stored().from().filter(CastStart::isByDay).isPresent());
        });
        this.steps(out, exported.steps());
        return FileSet.builder().text("scene.txt", out.toString()).build();
    }

    private void steps(@NotNull final StringBuilder out, @NotNull final List<ExportedStep> steps) {
        for (final ExportedStep step : steps) {
            final SceneStep stored = step.stored();
            if (this.forgets.contains(step.stored().payload().orElseThrow().type())) {
                continue;
            }
            if (!this.forgets.contains("begin") || step.outcomes().isEmpty()) {
                out.append(stored.payload().orElseThrow().type()).append('\n');
            }
            this.line(out, SceneFeature.TOGETHER, List.of(stored.start().with(), stored.start().after()));
            this.line(out, SceneFeature.DELAY, stored.start().delay());
            this.line(out, SceneFeature.GOES_ON, stored.holds());
            this.line(out, SceneFeature.EXACT_LENGTH, stored.length());
            this.line(out, SceneFeature.STEP_CONDITION, stored.when());
            step.read(CoreSteps.WALK).ifPresent(walk -> {
                final Spot to = walk.to();
                this.value(out, "walk.who", walk.who());
                this.value(out, "walk.to", step.spot(to).map(spot -> this.forgets.contains("pixels")
                        ? String.valueOf(Math.floor(spot.x() / 16)) : String.valueOf(spot.x())));
                this.line(out, SceneFeature.NEAR, to.as(Spot.NEAR).map(Spot.Near::who));
                this.line(out, SceneFeature.FIGURE_LAYER, to.layer());
                this.line(out, SceneFeature.PACE, walk.pace());
                this.line(out, SceneFeature.BLOCKED_RULE, walk.blocked());
            });
            step.read(CoreSteps.LINE).ifPresent(line -> {
                this.value(out, "line.who", line.speaker().orElse("nobody"));
                this.value(out, "line.text", step.text().key());
                this.line(out, SceneFeature.EXPRESSION, line.expression());
                this.line(out, SceneFeature.VOICE, line.voice());
            });
            step.read(CoreSteps.WAIT).ifPresent(wait -> this.value(out, "wait", wait.millis()));
            if (LATER.stream().anyMatch(type -> step.read(type).isPresent())) {
                this.value(out, "data", stored.payload().orElseThrow().data());
            }
            step.read(DANCE).ifPresent(dance -> {
                this.value(out, "dance.turns", dance.turns());
                this.value(out, "dance.style", dance.style());
            });
            step.read(SPIN).ifPresent(spin -> this.value(out, "spin.strength", spin.strength()));
            step.read(SONG).ifPresent(song -> this.value(out, "song.tune", song.tune()));
            this.changes(out, step.changes());
            this.answers(out, step.outcomes());
        }
    }

    private void answers(@NotNull final StringBuilder out, @NotNull final List<ExportedOutcome> answers) {
        for (final ExportedOutcome answer : answers.subList(0, this.forgets.contains("answers")
                ? Math.min(3, answers.size()) : answers.size())) {
            out.append("answer\n");
            this.value(out, "answer.text", answer.text().map(ExportedText::key).orElse(answer.id()));
            this.line(out, SceneFeature.ANSWER_CONDITION, answer.when());
            if (this.target.features().contains(SceneFeature.ANSWER_CHANGES)
                    && !this.forgets.contains(SceneFeature.ANSWER_CHANGES)) {
                this.changes(out, answer.changes());
            }
            if (!this.forgets.contains("answer.which") && !this.forgets.contains("answer.steps")) {
                this.steps(out, answer.steps());
            }
        }
        if (this.forgets.contains("answer.which")) {
            answers.forEach(answer -> this.steps(out, answer.steps()));
        }
        if (!answers.isEmpty() && !this.forgets.contains("end")) {
            out.append("end\n");
        }
    }

    private void changes(@NotNull final StringBuilder out, @NotNull final List<SceneChange> changes) {
        for (final SceneChange change : changes) {
            if (change.as(SceneChange.WORLD).isEmpty()) {
                continue;
            }
            final Effect effect = change.as(SceneChange.WORLD).get();
            if (this.forgets.contains("values")) {
                out.append(effect.name()).append('\n');
            } else {
                this.value(out, effect.name(), Effect.CODEC.encodeStart(JsonNodeOps.INSTANCE, effect)
                        .getOrThrow(IllegalArgumentException::new));
            }
        }
    }

    private void line(@NotNull final StringBuilder out, @NotNull final SceneFeature feature,
                      @NotNull final Object value) {
        if (this.target.features().contains(feature) || this.forgets.contains("left " + feature)) {
            this.value(out, feature, value);
        }
    }

    private void value(@NotNull final StringBuilder out, @NotNull final Object name, @NotNull final Object value) {
        if (!this.forgets.contains(name)) {
            out.append(name).append('=').append(value).append('\n');
        }
    }

    /**
     * The data of a step of a module.
     *
     * @param turns how many turns
     * @param style how it looks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Dance(int turns, @NotNull Optional<String> style) {
    }

    /**
     * The data of a step with others inside.
     *
     * @param strength how hard
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Spin(int strength) {
    }

    /**
     * The data of a step with a field of its own type.
     *
     * @param tune what is sung
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Song(@NotNull String tune) {
    }
}
