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

package de.splatgames.parison.dialog.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/**
 * A kind of node says what is wrong with it when it is made, not when somebody opens a conversation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NodeKindTest {

    private static final NodeType<Bow> BOW = NodeType.of(PayloadType.of(ModuleId.of("toy.nodes"), "bow"), 1, Bow.class);

    private static final String START = "Node kind " + BOW + ": ";

    @Test
    @DisplayName("the smallest kind has a title, which is its sentence too, and changes nothing")
    void smallestKind() {
        final NodeKind kind = draft("who").changesNothing();
        assertThat(kind.sentence()).isEqualTo(kind.title());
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
    @DisplayName("the record and the form do not have the same parts")
    void recordAndFormDiffer() {
        assertThatIllegalArgumentException().isThrownBy(() -> draft().changesNothing()).withMessage(START
                + "\"who\" of the record Bow has no field in the form, so nobody can fill it in. Add the field, or"
                + " make it an Optional.");
        assertThatIllegalArgumentException().isThrownBy(() -> draft("who", "depth").changesNothing())
                .withMessage(START + "The field \"depth\" is no component of the record Bow, so what people enter"
                        + " would be lost. There are: style, who.");
    }

    @Test
    @DisplayName("nobody knows what a node changes whose data cannot be read, so it does not say that it is nothing")
    void unreadableNodeChangesUnknown() {
        final ContributedPayload readable = BOW.node(new Bow("mira", Optional.empty()));
        final ContributedPayload newer = NodeType.of(BOW.payload(), 2, Bow.class)
                .node(new Bow("mira", Optional.empty()));
        final NodeKind nothing = draft("who").changes(bow -> List.of());
        final NodeKind container = draft("who").contains(bow -> List.of(Outcome.of("deep"), Outcome.of("not")));

        assertThat(nothing.changes(readable)).contains(List.of());
        assertThat(nothing.whyUnknown(readable)).isEmpty();
        for (final NodeKind kind : List.of(nothing, container)) {
            assertThat(kind.changes(newer)).isEmpty();
            assertThat(kind.whyUnknown(newer)).map(LocalizedText::text)
                    .contains("The data of this node cannot be read");
            assertThat(kind.outcomes(newer)).isEmpty();
            assertThat(kind.texts(newer)).isEmpty();
        }
        assertThat(container.changes(readable)).contains(List.of());
        assertThat(container.outcomes(readable)).extracting(Outcome::id).containsExactly("deep", "not");
    }

    @Test
    @DisplayName("a kind whose changes only the game knows says why")
    void changesUnknown() {
        final NodeKind kind = draft("who").changesUnknown(LocalizedText.of("Runs a script"));
        final ContributedPayload node = BOW.node(new Bow("mira", Optional.empty()));
        assertThat(kind.changes(node)).isEmpty();
        assertThat(kind.whyUnknown(node)).contains(LocalizedText.of("Runs a script"));
    }

    @Test
    @DisplayName("two texts with one name, or a name that does not fit behind the node, are refused")
    void textNames() {
        final ContributedPayload node = BOW.node(new Bow("mira", Optional.empty()));
        final NodeKind twice = draft("who").texts(bow -> List.of(slot("a"), slot("a"))).changesNothing();
        final NodeKind fits = draft("who").texts(bow -> List.of(slot("a".repeat(39)))).changesNothing();
        final NodeKind tooLong = draft("who").texts(bow -> List.of(slot("a".repeat(40)))).changesNothing();

        assertThat(fits.texts(node)).hasSize(1);
        assertThatIllegalArgumentException().isThrownBy(() -> twice.texts(node))
                .withMessage(START + "Two texts have the name \"a\".");
        assertThatIllegalArgumentException().isThrownBy(() -> tooLong.texts(node))
                .withMessage(START + "The text \"" + "a".repeat(40) + "\" has a name of more than 39 characters.");
    }

    @Test
    @DisplayName("the browser gets the title and the sentence in every language, the version and the form")
    void describesItself() {
        final NodeKind kind = NodeKind.of(BOW, LocalizedText.of("Bow", Map.of("de", "Verbeugen")))
                .sentence(LocalizedText.of("{who} bows"))
                .fields(FieldSchema.of(Field.of("who", LocalizedText.of("Who"), FieldType.TEXT))).changesNothing();
        final ObjectNode described = kind.describe();
        assertThat(described.remove("schema").isEmpty()).isFalse();
        assertThat(described).hasToString("{\"type\":\"toy.nodes:bow\",\"title\":{\"en\":\"Bow\","
                + "\"de\":\"Verbeugen\"},\"sentence\":{\"en\":\"{who} bows\"},\"version\":1,\"container\":false,"
                + "\"texts\":false}");
        assertThat(draft("who").texts(bow -> List.of()).changesNothing().describe()
                .get("texts").booleanValue()).isTrue();
    }

    @Test
    @DisplayName("the browser gets the ways of a container with their titles, where every node has the same ones")
    void describesItsWays() {
        final NodeKind fixed = draft("who").contains(List.of(
                Outcome.of("deep").title(LocalizedText.of("He bows", Map.of("de", "Er verbeugt sich"))),
                Outcome.of("not").when(Condition.ALWAYS)));
        final NodeKind dependent = draft("who").contains(bow -> List.of(Outcome.of(bow.who())));

        assertThat(fixed.describe().get("outcomes")).hasToString("[{\"id\":\"deep\",\"title\":{\"en\":\"He bows\","
                + "\"de\":\"Er verbeugt sich\"}},{\"id\":\"not\"}]");
        assertThat(fixed.describe().get("container").booleanValue()).isTrue();
        assertThat(fixed.outcomes(BOW.node(new Bow("mira", Optional.empty())))).extracting(Outcome::id)
                .containsExactly("deep", "not");
        assertThat(dependent.describe().has("outcomes")).isFalse();
        assertThat(draft("who").changesNothing().describe().has("outcomes")).isFalse();
        assertThatIllegalArgumentException().isThrownBy(() -> draft("who")
                .contains(List.of(Outcome.of("a"), Outcome.of("a")))).withMessage(START
                + "Two outcomes have the id \"a\".");
    }

    @Test
    @DisplayName("a title stays with an outcome whatever else is said about it")
    void outcomeKeepsItsTitle() {
        final LocalizedText title = LocalizedText.of("He bows");
        final Outcome outcome = Outcome.of("deep").title(title).when(Condition.ALWAYS).changes(List.of()).text("a");

        assertThat(outcome.title()).contains(title);
        assertThat(outcome.text()).contains("a");
        assertThat(Outcome.of("deep").text("a").title(title).text()).contains("a");
        assertThat(Outcome.of("deep").title()).isEmpty();
    }

    @Test
    @DisplayName("going on with a draft changes no kind that was already made")
    void finishedKindStays() {
        final NodeKind.Draft<Bow> draft = draft("who");
        final NodeKind kind = draft.changesNothing();
        draft.sentence(LocalizedText.of("{who} bows"));
        assertThat(kind.sentence()).isEqualTo(LocalizedText.of("Bow"));
    }

    @Test
    @DisplayName("data of a record survives a write and a read, a missing Optional too")
    void recordsRoundTrip() {
        for (final Bow bow : List.of(new Bow("mira", Optional.empty()), new Bow("tom", Optional.of("deep")))) {
            assertThat(BOW.read(BOW.node(bow))).contains(bow);
        }
    }

    @NotNull
    private static NodeKind.Draft<Bow> draft(@NotNull final String... fields) {
        return NodeKind.of(BOW, LocalizedText.of("Bow")).fields(FieldSchema.of(Arrays.stream(fields)
                .map(id -> Field.of(id, LocalizedText.of(id), FieldType.TEXT)).toArray(Field[]::new)));
    }

    @NotNull
    private static TextSlot slot(@NotNull final String name) {
        return TextSlot.builder(name).build();
    }

    /**
     * The data of the node.
     *
     * @param who   who bows
     * @param style how
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Bow(@NotNull String who, @NotNull Optional<String> style) {
    }
}
