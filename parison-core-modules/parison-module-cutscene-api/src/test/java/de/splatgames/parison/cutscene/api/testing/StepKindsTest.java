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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Each mistake in a kind of step that only shows with a real step has a message of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StepKindsTest {

    private static final PayloadType TOAST = PayloadType.of(ModuleId.of("toy.steps"), "toast");

    private static final StepType<Toast> TYPE = StepType.of(TOAST, 1, Toast.class);

    private static final Field MILLIS = Field.of("millis", LocalizedText.of("How long"), FieldType.INT).asMandatory();

    private static final ContributedPayload STEP = TYPE.step(new Toast(3));

    @Test
    @DisplayName("a kind that works with its examples passes, with texts and outcomes too")
    void passes() {
        assertThatCode(() -> StepKinds.check(draft().texts(toast -> List.of(slot("cheers")))
                .length(StepLength.field("millis"))
                .outcomes(toast -> List.of(Outcome.of("yes").text("cheers"), Outcome.of("no"))), STEP))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("all mistakes come in one message that names the kind")
    void oneMessage() {
        assertThatExceptionOfType(AssertionError.class).isThrownBy(() -> StepKinds.check(draft().changesNothing()))
                .withMessage("""
                        The kind of step "toy.steps:toast" does not work with its examples:
                        - There is no example. Pass a step to check(...): TYPE.step(...).""");
    }

    @Test
    @DisplayName("an example of another kind")
    void otherKind() {
        assertThat(problems(draft().changesNothing(), CoreSteps.WAIT.step(new Wait(5)))).containsExactly(
                "The example 1 is a step \"core.cutscene:wait\". Make it with the TYPE of this kind.");
    }

    @Test
    @DisplayName("an example with an empty mandatory field")
    void unfinishedExample() {
        assertThat(problems(draft().changesNothing(), STEP, new ContributedPayload(TOAST, TYPE.version(),
                JsonMapper.shared().readTree("{}")))).containsExactly("The example 2 leaves the field \"millis\" empty."
                + " Fill it in: an unfinished step cannot be checked.");
    }

    @Test
    @DisplayName("an example the codec does not read back")
    void unreadableExample() {
        assertThat(problems(kind(TYPE.codec().xmap(StepKindsTest::refuse, Function.identity())), STEP))
                .containsExactly("The example 1 cannot be read back. The codec and the constructor of the data have to"
                        + " accept what TYPE.step(...) writes.");
    }

    @Test
    @DisplayName("an example the codec changes")
    void changedExample() {
        assertThat(problems(kind(TYPE.codec().xmap(toast -> new Toast(toast.millis() + 1),
                Function.identity())), STEP)).containsExactly("The example 1 is not the same after it was read and"
                + " written. The codec loses or changes a value.");
    }

    @Test
    @DisplayName("an example nobody could enter")
    void exampleOutOfBounds() {
        assertThat(problems(StepKind.of(TYPE, LocalizedText.of("Toast")).fields(FieldSchema.of(
                MILLIS.withBounds(5, 9))).changesNothing(), STEP)).singleElement().asString()
                .startsWith("People cannot enter the example 1: the form says \"").contains("about \"millis\"")
                .endsWith("Change the example or the field.");
    }

    @Test
    @DisplayName("a length below 0")
    void negativeLength() {
        assertThat(problems(draft().length(StepLength.field("millis")).changesNothing(), TYPE.step(new Toast(-1))))
                .containsExactly("The length comes from \"millis\", which is below 0 in the example 1. Add"
                        + " withBounds(0, ...) to the field.");
    }

    @Test
    @DisplayName("two texts of one name")
    void textsTwice() {
        assertThat(problems(draft().texts(toast -> List.of(slot("a"), slot("a"))).changesNothing(), STEP))
                .containsExactly("texts(...) names two texts \"a\" for the example 1. Give each its own name.");
    }

    @Test
    @DisplayName("no outcomes, two of one id, or one with a text nobody declared")
    void outcomes() {
        assertThat(problems(draft().outcomes(toast -> List.of()), STEP)).containsExactly(
                "outcomes(...) names none for the example 1, so no step can lie inside.");
        assertThat(problems(draft().outcomes(toast -> List.of(Outcome.of("a"), Outcome.of("a"))), STEP))
                .containsExactly("outcomes(...) names two outcomes \"a\" for the example 1. Give each its own id.");
        assertThat(problems(draft().outcomes(toast -> List.of(Outcome.of("a").text("b"))), STEP)).containsExactly(
                "The outcome \"a\" has the text \"b\", which texts(...) does not name. Add it there, or nobody can"
                        + " write it.");
    }

    @Test
    @DisplayName("a length that waits for a text nobody declared")
    void lengthWithoutText() {
        assertThat(problems(draft().length(StepLength.untilPlayer("cheers")).changesNothing(), STEP)).containsExactly(
                "The length waits for the text \"cheers\", which texts(...) does not name. Add it there.");
    }

    @Test
    @DisplayName("a function that fails")
    void functionsFail() {
        assertThat(problems(draft().changes(toast -> {
            throw new IllegalStateException("spilled");
        }), STEP)).containsExactly("changes(...) fails for the example 1: java.lang.IllegalStateException: spilled");
        assertThat(problems(draft().texts(toast -> {
            throw new IllegalStateException("spilled");
        }).outcomes(toast -> {
            throw new IllegalStateException("broken");
        }), STEP)).containsExactly("texts(...) fails for the example 1: java.lang.IllegalStateException: spilled",
                "outcomes(...) fails for the example 1: java.lang.IllegalStateException: broken");
    }

    @Test
    @DisplayName("an outcome has a title for the editor besides the player's text, and one of them is enough")
    void outcomeTitle() {
        final Outcome outcome = Outcome.of("heads").titled(LocalizedText.of("Heads"));
        assertThat(outcome.title()).contains(LocalizedText.of("Heads"));
        assertThat(outcome.text()).isEmpty();
        assertThat(Outcome.of("heads").title()).isEmpty();
        assertThat(outcome.text("cheers").title()).as("kept").contains(LocalizedText.of("Heads"));
    }

    @NotNull
    private static Toast refuse(@NotNull final Toast toast) {
        throw new IllegalArgumentException("no " + toast);
    }

    @NotNull
    private static StepKind.Draft<Toast> draft() {
        return StepKind.of(TYPE, LocalizedText.of("Toast")).fields(FieldSchema.of(MILLIS));
    }

    @NotNull
    private static StepKind kind(@NotNull final Codec<Toast> codec) {
        return StepKind.of(StepType.of(TOAST, 1, codec), LocalizedText.of("Toast")).fields(FieldSchema.of(MILLIS))
                .changesNothing();
    }

    @NotNull
    private static TextSlot slot(@NotNull final String name) {
        return TextSlot.builder(name).build();
    }

    @NotNull
    private static List<String> problems(@NotNull final StepKind kind, @NotNull final ContributedPayload... examples) {
        return new StepKindCheck(kind, List.of(examples)).problems();
    }

    /**
     * The data of the step.
     *
     * @param millis how long
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Toast(int millis) {
    }
}
