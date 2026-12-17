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

package de.splatgames.parison.cutscene.api.step;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.DataFixers;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.world.api.extension.TermContext;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/**
 * A kind of step says what is wrong with it when it is made, not when somebody opens a scene.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StepKindTest {

    private static final StepType<Bow> BOW = StepType.of(PayloadType.of(ModuleId.of("toy.steps"), "bow"), 1, Bow.class);

    private static final String START = "Step kind " + BOW + ": ";

    @Test
    @DisplayName("the smallest kind has a title, which is its sentence too, and changes nothing")
    void smallestKind() {
        final StepKind kind = draft("who").changesNothing();
        assertThat(kind.sentence()).isEqualTo(kind.title());
        assertThat(kind.length().millis()).hasValue(0);
        assertThat(kind.isContainer()).isFalse();
    }

    @Test
    @DisplayName("a sentence names a field the form does not have, in a translation too")
    void sentenceNamesNoField() {
        final String rest = "names the field \"whom\", which the form does not have. There are: who.";
        assertThatIllegalArgumentException().isThrownBy(() -> draft("who")
                .sentence(LocalizedText.of("{whom} bows")).changesNothing())
                .withMessage(START + "The sentence \"{whom} bows\" " + rest);
        assertThatIllegalArgumentException().isThrownBy(() -> draft("who")
                .sentence(LocalizedText.of("{who} bows", Map.of("de", "{whom} verbeugt sich"))).changesNothing())
                .withMessage(START + "The sentence \"{whom} verbeugt sich\" " + rest);
    }

    @Test
    @DisplayName("a length comes from a field the form does not have, or from one that is no number")
    void lengthNamesNoField() {
        assertThatIllegalArgumentException().isThrownBy(() -> draft("who")
                .length(StepLength.field("millis")).changesNothing()).withMessage(START
                + "The length comes from the field \"millis\", which the form does not have. There are: who.");
        assertThatIllegalArgumentException().isThrownBy(() -> draft("who")
                .length(StepLength.field("who")).changesNothing()).withMessage(START
                + "The length comes from the field \"who\", which is no FieldType.INT: a length is whole"
                + " milliseconds.");
        assertThatIllegalArgumentException().isThrownBy(() -> StepLength.millis(-1))
                .withMessage("A length is 0 or more milliseconds, not -1");
    }

    @Test
    @DisplayName("the record and the form do not have the same parts")
    void recordAndFormDiffer() {
        assertThatIllegalArgumentException().isThrownBy(() -> draft().changesNothing()).withMessage(START
                + "\"who\" of the record Bow has no field \"who\" in the form, so nobody can fill it in. Add the"
                + " field, or make it an Optional.");
        assertThatIllegalArgumentException().isThrownBy(() -> draft("who", "depth").changesNothing())
                .withMessage(START + "The field \"depth\" is no component of the record Bow, so what people enter"
                        + " would be lost. There are: style, who.");
    }

    @Test
    @DisplayName("a step whose data cannot be read may change anything, so it says that it is unknown")
    void unreadableStepChangesUnknown() {
        final StepKind kind = draft("who").changes(bow -> List.of());
        final StepType<Bow> newer = StepType.of(BOW.payload(), 2, Bow.class)
                .withFixes(DataFixers.none(new DataVersion(2)));
        final StepContext context = new NoContext();
        assertThat(kind.changes(BOW.step(new Bow("mira", Optional.empty())), context)).isEmpty();
        assertThat(kind.changes(newer.step(new Bow("mira", Optional.empty())), context)).hasSize(1);
        assertThat(kind.texts(newer.step(new Bow("mira", Optional.empty())))).isEmpty();
    }

    @Test
    @DisplayName("going on with a draft changes no kind that was already made")
    void finishedKindStays() {
        final StepKind.Draft<Bow> draft = draft("who");
        final StepKind kind = draft.changesNothing();
        draft.sentence(LocalizedText.of("{who} bows")).length(StepLength.millis(9));
        assertThat(kind.sentence()).isEqualTo(LocalizedText.of("Bow"));
        assertThat(kind.length().millis()).hasValue(0);
    }

    @Test
    @DisplayName("data of a record survives a write and a read, a missing Optional too")
    void recordsRoundTrip() {
        for (final Bow bow : List.of(new Bow("mira", Optional.empty()), new Bow("tom", Optional.of("deep")))) {
            assertThat(BOW.read(BOW.step(bow))).contains(bow);
        }
    }

    @Test
    @DisplayName("the description tells the browser everything a list and a form need")
    void describes() {
        final ObjectNode described = draft("who").sentence(LocalizedText.of("{who} bows", Map.of("de",
                "{who} verbeugt sich"))).length(StepLength.millis(900)).changesNothing().describe();

        assertThat(described.propertyNames()).containsExactly("type", "version", "title", "sentence", "container",
                "schema", "length");
        assertThat(described.get("type").stringValue()).isEqualTo("toy.steps:bow");
        assertThat(described.get("sentence").toString())
                .isEqualTo("{\"en\":\"{who} bows\",\"de\":\"{who} verbeugt sich\"}");
        assertThat(described.get("length").toString()).isEqualTo("{\"kind\":\"millis\",\"millis\":900}");
        assertThat(described.get("schema").toString()).contains("\"who\"");
        assertThat(draft("who").length(StepLength.untilPlayer()).changesNothing().describe().get("length").toString())
                .isEqualTo("{\"kind\":\"until-player\"}");
    }

    @NotNull
    private static StepKind.Draft<Bow> draft(@NotNull final String... fields) {
        return StepKind.of(BOW, LocalizedText.of("Bow")).fields(FieldSchema.of(Arrays.stream(fields)
                .map(id -> Field.of(id, LocalizedText.of(id), FieldType.TEXT).asMandatory()).toArray(Field[]::new)));
    }

    /**
     * The data of the step.
     *
     * @param who   who bows
     * @param style how
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Bow(@NotNull String who, @NotNull Optional<String> style) {
    }

    /**
     * A context nobody asks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NoContext implements StepContext {

        /**
         * Answers nobody.
         *
         * @param who the cast member
         * @return nobody
         */
        @NotNull
        @Override
        public Optional<CastMember> member(@NotNull final String who) {
            return Optional.empty();
        }

        /**
         * Answers nowhere.
         *
         * @param who the cast member
         * @return nowhere
         */
        @NotNull
        @Override
        public Optional<Spot> spot(@NotNull final String who) {
            return Optional.empty();
        }

        /**
         * Answers nothing, it fails.
         *
         * @return nothing, it fails
         */
        @NotNull
        @Override
        public TermContext world() {
            throw new AssertionError("nobody asks");
        }
    }
}
