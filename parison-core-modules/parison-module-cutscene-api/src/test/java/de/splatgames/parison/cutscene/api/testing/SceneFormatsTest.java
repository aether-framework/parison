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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.SceneFeature;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.DataFixers;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Every mistake between a target and its format has one message that names it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneFormatsTest {

    private static final ContributedPayload DANCE = dance(2);

    private static final ContributedPayload SPIN = ToyFormat.SPIN.step(new ToyFormat.Spin(2));

    private static final LocalizedText WHY = LocalizedText.of("The game does without");

    @Test
    @DisplayName("a format that writes everything its target names passes")
    void completeFormatPasses() {
        assertThatCode(() -> SceneFormats.check(new ToyFormat(ToyFormat.everything()
                .plays(ToyFormat.SPIN, ToyFormat.SONG).build()), ToyFormat.KINDS, DANCE, dance(3), SPIN, song("a"),
                song("b")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a small target passes with what it names")
    void smallTargetPasses() {
        for (final StepType<?> kind : SampleSteps.core().keySet()) {
            final SceneTarget.Builder target = target().plays(kind);
            if (kind.equals(CoreSteps.CHANGE)) {
                target.effects(Effect.TIME);
            }
            assertThatCode(() -> SceneFormats.check(new ToyFormat(target.build()))).as("%s", kind)
                    .doesNotThrowAnyException();
        }
    }

    @Test
    @DisplayName("there is a sample of each kind of step and each change Parison has")
    void samplesAreComplete() throws IllegalAccessException {
        for (final var field : CoreSteps.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.get(null) instanceof final StepType<?> kind) {
                assertThat(SampleSteps.core()).containsKey(kind);
            }
        }
        for (final var field : Effect.class.getFields()) {
            if (field.get(null) instanceof final Effect.Kind<?> kind) {
                assertThat(SampleSteps.effects(kind)).hasSizeGreaterThan(1).doesNotHaveDuplicates()
                        .allMatch(effect -> effect.as(kind).isPresent());
            }
        }
    }

    @Test
    @DisplayName("a kind that is played but not written")
    void kindNotWritten() {
        assertThat(problems(ToyFormat.everything(), ToyFormat.DANCE.payload())).containsExactly(
                "The target plays \"toy.steps:dance\", but write(...) writes nothing for it. Write it, or take it out"
                        + " of plays(...).");
    }

    @Test
    @DisplayName("a kind of a module without an example")
    void exampleMissing() {
        assertThat(problemsOf(new ToyFormat(ToyFormat.everything().build()))).containsExactly(
                "The target plays \"toy.steps:dance\", a kind the check does not know. Pass its StepKind and an"
                        + " example to check(...): TYPE.step(...).");
    }

    @Test
    @DisplayName("an example of a kind the target does not play")
    void exampleNotPlayed() {
        assertThat(problemsOf(new ToyFormat(target().plays(CoreSteps.WAIT).build()), DANCE)).containsExactly(
                "There is an example of \"toy.steps:dance\", but the target does not play it. Add its StepType to"
                        + " plays(...).");
    }

    @Test
    @DisplayName("an example the target's own step type cannot read")
    void exampleUnreadable() {
        final StepType<ToyFormat.Dance> newer = StepType.of(ToyFormat.DANCE.payload(), 2, ToyFormat.Dance.class)
                .withFixes(DataFixers.none(new DataVersion(2)));
        final StepKind kind = StepKind.of(newer, LocalizedText.of("Dance")).fields(ToyFormat.KINDS.getFirst().fields())
                .changesNothing();
        assertThat(new SceneFormatCheck(new ToyFormat(ToyFormat.everything().build()), List.of(kind),
                List.of(newer.step(new ToyFormat.Dance(1, Optional.empty())))).problems()).containsExactly(
                "The example of \"toy.steps:dance\" cannot be read with the target's StepType. Make the example with"
                        + " the same one: TYPE.step(...).");
    }

    @Test
    @DisplayName("two examples that give the same files, where the check cannot change the field itself")
    void examplesSame() {
        final SceneTarget.Builder target = ToyFormat.everything().plays(ToyFormat.SONG);
        assertThat(problemsOf(new ToyFormat(target.build(), "song.tune"), DANCE, song("a"), song("b")))
                .containsExactly("Two different examples of \"toy.steps:song\" give the same files. Write the value"
                        + " they differ in.");
        assertThat(problemsOf(new ToyFormat(target.build()), DANCE, song("a"), song("b"))).isEmpty();
    }

    @Test
    @DisplayName("a field of a type only its module knows needs a second example")
    void fieldNeedsSecondExample() {
        assertThat(problemsOf(new ToyFormat(ToyFormat.everything().plays(ToyFormat.SONG).build()), DANCE, song("a")))
                .containsExactly("The check cannot change the field \"tune\" of \"toy.steps:song\" by itself. Pass a"
                        + " second example that differs in it, or add asNotExported() to the field.");
    }

    @Test
    @DisplayName("a field of a module's step that is not written is found with one example, an empty one too")
    void fieldNotWritten() {
        for (final String field : List.of("turns", "style")) {
            assertThat(problemsOf(new ToyFormat(ToyFormat.everything().build(), "dance." + field), DANCE))
                    .containsExactly("write(...) does not write the field \"" + field + "\" of \"toy.steps:dance\"."
                            + " Write it, or add asNotExported() to the field.");
        }
    }

    @Test
    @DisplayName("a field that does not belong into exports need not be written")
    void fieldNotExported() {
        final StepKind kind = StepKind.of(ToyFormat.DANCE, LocalizedText.of("Dance")).fields(FieldSchema.of(
                Field.of("turns", LocalizedText.of("Turns"), FieldType.INT).asMandatory().asNotExported(),
                Field.of("style", LocalizedText.of("Style"), FieldType.TEXT))).changesNothing();
        assertThat(new SceneFormatCheck(new ToyFormat(ToyFormat.everything().build(), "dance.turns"), List.of(kind),
                List.of(DANCE, dance(3))).problems()).isEmpty();
    }

    @Test
    @DisplayName("an example without its StepKind")
    void kindMissing() {
        assertThat(new SceneFormatCheck(new ToyFormat(ToyFormat.everything().build()), List.of(), List.of(DANCE))
                .problems()).containsExactly("There is an example of \"toy.steps:dance\", but not its StepKind. Pass it"
                + " as well: check(format, List.of(...), ...).");
    }

    @Test
    @DisplayName("a StepKind with a mistake is named instead of what follows from it")
    void kindWithMistake() {
        final StepKind kind = StepKind.of(ToyFormat.SPIN, LocalizedText.of("Spin")).fields(FieldSchema.of(
                Field.of("strength", LocalizedText.of("Strength"), FieldType.INT).asMandatory()))
                .outcomes(spin -> List.of());
        assertThat(new SceneFormatCheck(new ToyFormat(target().plays(ToyFormat.SPIN).build()), List.of(kind),
                List.of(SPIN)).problems()).contains("The StepKind \"toy.steps:spin\" has a mistake: outcomes(...) names"
                + " none for the example 1, so no step can lie inside.").noneMatch(problem -> problem
                .contains("does not know"));
    }

    @Test
    @DisplayName("an example the target refuses, because an outcome changes something the engine does not know")
    void exampleRefused() {
        final StepKind kind = StepKind.of(ToyFormat.SPIN, LocalizedText.of("Spin")).fields(FieldSchema.of(
                Field.of("strength", LocalizedText.of("Strength"), FieldType.INT).asMandatory()))
                .outcomes(spin -> List.of(Outcome.of("hit").changes(List.of(
                        SceneChange.world(Effect.fact(FactKey.count("toy.steps:hit", "a"), Effect.Change.ADD,
                                new VariableValue.IntegerValue(1)))))));
        final SceneTarget target = target().plays(CoreSteps.WAIT, ToyFormat.SPIN).effects(Effect.FLAG)
                .supports(SceneFeature.ANSWER_CHANGES).build();
        assertThat(new SceneFormatCheck(new ToyFormat(target), List.of(kind), List.of(SPIN)).problems())
                .singleElement().asString().startsWith("The target refuses the example of \"toy.steps:spin\": ")
                .contains("Changing a fact").endsWith(" Name what it needs in the target, or pass an example without"
                        + " it.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "IF | answer.steps | write(...) loses the steps inside a condition.",
            "IF | answer.which | write(...) does not write which one the steps inside a condition belong to.",
            "IF | end | write(...) does not write where a condition ends",
            "MEMORY | answer.steps | write(...) loses the steps inside a memory.",
            "MEMORY | end | write(...) does not write where a memory ends"
    })
    @DisplayName("the steps inside a condition and inside a memory are compared like those of a choice")
    void conditionsAndMemories(@NotNull final String kind, @NotNull final String forgotten,
                               @NotNull final String message) {
        final StepType<?> type = kind.equals("IF") ? CoreSteps.IF : CoreSteps.MEMORY;

        assertThat(problems(target().plays(type, CoreSteps.WAIT), forgotten))
                .anySatisfy(problem -> assertThat(problem).startsWith(message));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "answer.steps | write(...) loses the steps inside an outcome of \"toy.steps:spin\". Write outcome.steps()"
                    + " as well.",
            "answer.which | write(...) does not write which one the steps inside an outcome of \"toy.steps:spin\""
                    + " belong to.",
            "end | write(...) does not write where an outcome of \"toy.steps:spin\" ends: a step inside the last one"
                    + " gives the same files as a step behind it. Write an end after the last outcome.",
            "answer.text | write(...) does not write the texts of \"toy.steps:spin\". Write step.text(...).key() or its"
                    + " texts."
    })
    @DisplayName("a module's step with others inside is compared like a choice")
    void outcomesNotWritten(@NotNull final String forgotten, @NotNull final String message) {
        final SceneTarget target = target().plays(CoreSteps.WAIT, ToyFormat.SPIN).build();
        assertThat(problemsOf(new ToyFormat(target), SPIN)).isEmpty();
        assertThat(problemsOf(new ToyFormat(target, forgotten), SPIN)).containsExactly(message);
    }

    @Test
    @DisplayName("two choices in a row run together if nothing says where one begins or ends")
    void choicesRunTogether() {
        final SceneTarget target = target().plays(CoreSteps.WAIT, CoreSteps.CHOICE).build();
        assertThat(problemsOf(new ToyFormat(target, "begin", "end"))).containsExactly(
                "Two choices in a row run together: one answer and then two give the same files as two answers and then"
                        + " one. Write where a choice begins and where it ends.");
        assertThat(problemsOf(new ToyFormat(target, "begin"))).isEmpty();
        assertThat(problemsOf(new ToyFormat(target, "end"))).containsExactly(
                "write(...) does not write where an answer ends: a step inside the last one gives the same files as a"
                        + " step behind it. Write an end after the last outcome.");
    }

    @Test
    @DisplayName("the changes of answers need a step with outcomes, which a module's may be")
    void outcomesAreAnswers() {
        final SceneTarget target = target().plays(CoreSteps.WAIT, ToyFormat.SPIN).effects(Effect.FLAG)
                .supports(SceneFeature.ANSWER_CONDITION, SceneFeature.ANSWER_CHANGES).build();
        assertThat(problemsOf(new ToyFormat(target), SPIN)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "walk.who | Two steps \"core.cutscene:walk\" that differ in who walks give the same files. Write"
                    + " that too.",
            "walk.to | Two steps \"core.cutscene:walk\" that differ in where they walk to give the same files. Write"
                    + " that too.",
            "wait | Two steps \"core.cutscene:wait\" that differ in how long they wait give the same files. Write"
                    + " that too.",
            "line.who | Two steps \"core.cutscene:line\" that differ in who speaks give the same files. Write"
                    + " that too.",
            "line.text | write(...) does not write what somebody says. Write step.text().key() or its texts.",
            "pixels | Two spots in one cell give the same files. Write x() and y() of the spot, or add needsCells()"
                    + " to the target.",
            "answer.text | write(...) does not write the text of an answer. Write outcome.text().key() or its texts.",
            "answers | A choice with 8 answers gives the same files as one with 7. Write every answer, or set"
                    + " maxAnswers(...) in the target.",
            "answer.steps | write(...) loses the steps inside an answer. Write outcome.steps() as well.",
            "answer.which | write(...) does not write which one the steps inside an answer belong to."
    })
    @DisplayName("a value of Parison's own steps that is not written")
    void valueNotWritten(@NotNull final String forgotten, @NotNull final String message) {
        assertThat(problems(ToyFormat.everything(), forgotten)).contains(message);
    }

    @Test
    @DisplayName("fewer answers are written than maxAnswers names")
    void maxAnswersNotWritten() {
        assertThat(problems(ToyFormat.everything().maxAnswers(5), "answers")).containsExactly(
                "A choice with 5 answers gives the same files as one with 4. Write every answer, or set"
                        + " maxAnswers(...) in the target.");
        assertThat(problems(ToyFormat.everything().maxAnswers(3), "answers")).isEmpty();
        assertThat(problems(ToyFormat.everything().maxAnswers(1))).isEmpty();
    }

    @Test
    @DisplayName("a target that needs cells may round to cells")
    void needsCellsAllowsCells() {
        assertThat(problems(ToyFormat.everything().needsCells(), "pixels")).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(SceneFeature.class)
    @DisplayName("a feature that is supported but not written")
    void featureNotWritten(@NotNull final SceneFeature feature) {
        assertThat(problems(ToyFormat.everything(), feature)).singleElement().asString()
                .startsWith("The target supports SceneFeature." + feature + ", but write(...) does not write it: ")
                .endsWith(", and the files are the same. Write it, or name the feature in leavesOut(...).");
    }

    @ParameterizedTest
    @EnumSource(SceneFeature.class)
    @DisplayName("a feature that is left out passes, and is named if it is written after all")
    void leftOutButWritten(@NotNull final SceneFeature feature) {
        final SceneTarget.Builder target = target().plays(CoreSteps.WALK, CoreSteps.LINE, CoreSteps.CHOICE)
                .effects(Effect.FLAG).leavesOut(feature, WHY);
        if (feature != SceneFeature.ANSWER_CHANGES) {
            target.supports(SceneFeature.ANSWER_CHANGES);
        } else {
            target.plays(CoreSteps.CHANGE);
        }
        assertThat(problemsOf(new ToyFormat(target.build()))).isEmpty();
        if (feature != SceneFeature.ANSWER_CHANGES) {
            assertThat(problemsOf(new ToyFormat(target.build(), "left " + feature))).singleElement().asString()
                    .startsWith("The target leaves out SceneFeature." + feature + ", but write(...) writes it: ")
                    .endsWith(", and the files differ. Name the feature in supports(...).");
        }
    }

    @ParameterizedTest
    @CsvSource({"NEAR,walk", "PACE,walk", "BLOCKED_RULE,walk", "EXPRESSION,line", "VOICE,line",
            "ANSWER_CONDITION,choice"})
    @DisplayName("a feature of a kind of step that is not played")
    void featureWithoutKind(@NotNull final SceneFeature feature, @NotNull final String kind) {
        assertThat(problemsOf(new ToyFormat(target().plays(CoreSteps.WAIT).supports(feature).build())))
                .containsExactly("The target names SceneFeature." + feature + " but does not play \"core.cutscene:"
                        + kind + "\", the only step that has it. Add the kind to plays(...), or take the feature"
                        + " out.");
    }

    @Test
    @DisplayName("changes are played but none is named")
    void changesWithoutEffects() {
        final String rest = " but names no change. Name the ones the engine knows in effects(...), such as"
                + " Effect.FLAG.";
        assertThat(problemsOf(new ToyFormat(target().plays(CoreSteps.CHANGE).build())))
                .containsExactly("The target plays CoreSteps.CHANGE" + rest);
        assertThat(problemsOf(new ToyFormat(target().plays(CoreSteps.CHOICE)
                .supports(SceneFeature.ANSWER_CHANGES).build())))
                .containsExactly("The target plays SceneFeature.ANSWER_CHANGES" + rest);
    }

    @Test
    @DisplayName("changes are named but nothing makes them")
    void effectsWithoutChanges() {
        assertThat(problemsOf(new ToyFormat(target().plays(CoreSteps.WAIT).effects(Effect.FLAG).build())))
                .containsExactly("The target names effects(...), but nothing that makes them. Add CoreSteps.CHANGE to"
                        + " plays(...) or SceneFeature.ANSWER_CHANGES to supports(...).");
    }

    @Test
    @DisplayName("a change that is named but not written")
    void effectNotWritten() {
        assertThat(problemsOf(new ToyFormat(target().plays(CoreSteps.CHANGE).effects(Effect.FLAG, Effect.VARIABLE)
                .build(), "variable"))).containsExactly("The target names the change \"variable\", but write(...)"
                + " writes nothing for it. Write step.changes(), or take it out of effects(...).");
    }

    @Test
    @DisplayName("a change whose values are not written")
    void effectValuesNotWritten() {
        assertThat(problemsOf(new ToyFormat(target().plays(CoreSteps.CHANGE).effects(Effect.FLAG).build(), "values")))
                .containsExactly("Two different changes \"flag\" give the same files. Write all its values.");
    }

    @Test
    @DisplayName("a target that plays nothing")
    void playsNothing() {
        assertThat(problemsOf(new ToyFormat(target().build()))).containsExactly(
                "The target plays no kind of step. Name some in plays(...).");
    }

    @Test
    @DisplayName("a format with another name than its target")
    void otherName() {
        assertThat(problemsOf(new OtherFormat(target().plays(CoreSteps.WAIT).build()).named("toy-scene")))
                .containsExactly("name() is \"toy-scene\", but the target is for \"toy\". Do not override name().");
    }

    @Test
    @DisplayName("a refusal of its own that lets through what the target refuses")
    void refusalLetsThrough() {
        assertThat(problemsOf(new OtherFormat(target().plays(CoreSteps.WAIT).build()).refusesNothing()))
                .containsExactly("refusal(...) lets a scene through that the target refuses. Do not override it, or"
                        + " return SceneFormat.super.refusal(scene) first.");
    }

    @Test
    @DisplayName("a format that always fails is named once, and one that fails on a kind of step names the kind")
    void writeThrows() {
        assertThat(problemsOf(new OtherFormat(target().plays(CoreSteps.WAIT).build()).writes(SceneFormatsTest::fails)))
                .containsExactly("write(...) fails on a scene the target allows:"
                        + " java.lang.IllegalStateException: no disk");
        assertThat(problemsOf(new OtherFormat(target().plays(CoreSteps.WAIT, CoreSteps.END).build())
                .writes(SceneFormatsTest::failsOnEnd))).containsExactly("write(...) fails on a scene the target"
                + " allows, with the step \"core.cutscene:end\":"
                + " java.lang.IllegalStateException: no end");
    }

    @ParameterizedTest
    @CsvSource({"walk", "line", "choice"})
    @DisplayName("a kind of Parison that is not written is named once, not once more per value and feature")
    void coreKindNotWrittenIsNamedOnce(@NotNull final String kind) {
        final PayloadType type = PayloadType.of(ModuleId.of("core.cutscene"), kind);
        assertThat(problems(ToyFormat.everything(), type)).singleElement().asString()
                .startsWith("The target plays \"" + type + "\", but write(...) writes nothing for it.");
    }

    @Test
    @DisplayName("a format that writes the same scene in two ways")
    void writesDiffer() {
        final AtomicInteger calls = new AtomicInteger();
        assertThat(problemsOf(new OtherFormat(target().plays(CoreSteps.WAIT).build())
                .writes(scene -> FileSet.builder().text("scene.txt", "" + calls.incrementAndGet()).build())))
                .containsExactly("write(...) writes the same scene in two ways. Leave out the time, random values"
                        + " and the order of a HashMap.");
    }

    @Test
    @DisplayName("files that do not fit the shape")
    void shapeDiffers() {
        assertThat(problemsOf(new OtherFormat(target().plays(CoreSteps.WAIT).build())
                .shaped(ExportShape.file("scene.json"))))
                .singleElement().asString().startsWith("The files do not fit shape(): ").contains("scene.txt");
    }

    @Test
    @DisplayName("all mistakes come in one message, a line each")
    void oneMessage() {
        assertThatExceptionOfType(AssertionError.class).isThrownBy(() -> SceneFormats.check(
                new ToyFormat(target().plays(CoreSteps.WAIT, CoreSteps.END).build(), "wait",
                        CoreSteps.END.payload()))).withMessage("""
                The scene format "toy" and its target do not fit together:
                - The target plays "core.cutscene:end", but write(...) writes nothing for it. Write it, or take it \
                out of plays(...).
                - Two steps "core.cutscene:wait" that differ in how long they wait give the same files. Write that \
                too.""");
    }

    @NotNull
    private static FileSet fails(@NotNull final ExportedScene scene) {
        throw new IllegalStateException("no disk");
    }

    @NotNull
    private static FileSet failsOnEnd(@NotNull final ExportedScene scene) {
        if (scene.allSteps().stream().anyMatch(step -> step.read(CoreSteps.END).isPresent())) {
            throw new IllegalStateException("no end");
        }
        return new ToyFormat(target().build()).write(scene);
    }

    @NotNull
    private static SceneTarget.Builder target() {
        return SceneTarget.of("toy", LocalizedText.of("Toy"));
    }

    @NotNull
    private static ContributedPayload dance(final int turns) {
        return ToyFormat.DANCE.step(new ToyFormat.Dance(turns, Optional.empty()));
    }

    @NotNull
    private static ContributedPayload song(@NotNull final String tune) {
        return ToyFormat.SONG.step(new ToyFormat.Song(tune));
    }

    @NotNull
    private static List<String> problems(@NotNull final SceneTarget.Builder target, @NotNull final Object... forgets) {
        return problemsOf(new ToyFormat(target.build(), forgets), DANCE);
    }

    @NotNull
    private static List<String> problemsOf(@NotNull final SceneFormat format,
                                           @NotNull final ContributedPayload... examples) {
        return new ArrayList<>(new SceneFormatCheck(format, ToyFormat.KINDS, Arrays.asList(examples)).problems());
    }

    /**
     * A format that does one thing in its own way.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OtherFormat extends ToyFormat {

        private String name = "toy";

        private ExportShape shape = ExportShape.directory();

        private boolean refuses = true;

        private Function<ExportedScene, FileSet> writer = super::write;

        private OtherFormat(@NotNull final SceneTarget target) {
            super(target);
        }

        @NotNull
        private OtherFormat named(@NotNull final String other) {
            this.name = other;
            return this;
        }

        @NotNull
        private OtherFormat shaped(@NotNull final ExportShape other) {
            this.shape = other;
            return this;
        }

        @NotNull
        private OtherFormat refusesNothing() {
            this.refuses = false;
            return this;
        }

        @NotNull
        private OtherFormat writes(@NotNull final Function<ExportedScene, FileSet> other) {
            this.writer = other;
            return this;
        }

        /**
         * Returns the name of the format.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Returns which files there are.
         *
         * @return the shape
         */
        @NotNull
        @Override
        public ExportShape shape() {
            return this.shape;
        }

        /**
         * Tells whether the scene is refused.
         *
         * @param scene the scene
         * @return the refusal
         */
        @NotNull
        @Override
        public Optional<FormatRefusal> refusal(@NotNull final ExportedScene scene) {
            return this.refuses ? super.refusal(scene) : Optional.empty();
        }

        /**
         * Writes the scene.
         *
         * @param scene the scene
         * @return the files
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final ExportedScene scene) {
            return this.writer.apply(scene);
        }
    }
}
