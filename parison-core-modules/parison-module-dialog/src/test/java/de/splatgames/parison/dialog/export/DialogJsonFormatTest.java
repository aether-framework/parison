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

package de.splatgames.parison.dialog.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.play.RandomTalk;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.dialog.play.TalkServices;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.format.text.TreeText;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;

/**
 * Tests {@link DialogJsonFormat}: the same conversation gives the same bytes, and nothing is left out without a
 * refusal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("DialogJsonFormat")
final class DialogJsonFormatTest {

    /**
     * The format under test.
     */
    private static final DialogJsonFormat FORMAT = new DialogJsonFormat();

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.rangeClosed(1, 300).toArray());
    }

    /**
     * Exports a conversation.
     *
     * @param dialog the conversation
     * @param texts  its texts
     * @return the file's text
     */
    @NotNull
    private static String export(@NotNull final DialogDocument dialog,
                                 @NotNull final Map<String, Map<String, String>> texts) {
        return FORMAT.write(dialog, ExportCases.project(dialog, texts)).text("dialog.json");
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the same conversation gives the same bytes whatever order it was stored and its texts loaded in")
    void sameBytesInAnyOrder(final long seed) {
        final Random random = new Random(seed);
        final DialogDocument dialog = new RandomTalk(random, false).dialog(30);
        final Map<String, Map<String, String>> texts = ExportCases.texts(dialog, random);
        final String first = export(dialog, texts);
        for (int round = 0; round < 3; round++) {
            final Map.Entry<DialogDocument, Map<String, Map<String, String>>> mixed = ExportCases.mixed(dialog, texts,
                    random);
            assertThat(export(mixed.getKey(), mixed.getValue())).isEqualTo(first);
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every node is written once and every word comes back")
    void nothingIsLeftOut(final long seed) {
        final Random random = new Random(seed);
        final DialogDocument dialog = new RandomTalk(random, false).dialog(30);
        final Map<String, Map<String, String>> texts = ExportCases.texts(dialog, random);
        final JsonNode file = TreeText.parseJson(export(dialog, texts)).getOrThrow(IllegalStateException::new);
        final List<String> ids = file.get("dialog").get("nodes").valueStream().map(node -> node.get("id").asString())
                .toList();
        assertThat(ids).containsExactlyInAnyOrderElementsOf(dialog.nodes().stream().map(DialogNode::id).toList());
        final Map<String, Map<String, String>> found = new HashMap<>();
        for (final JsonNode node : file.get("dialog").get("nodes")) {
            final String id = node.get("id").asString();
            collect(found, TextNames.ofLine(id), node.get("text"));
            node.path("choice").path("answers").forEach(answer ->
                    collect(found, TextNames.ofAnswer(id, answer.get("id").asString()), answer.get("text")));
            node.path("texts").properties().forEach(text -> collect(found, text.getKey(), text.getValue()));
        }
        file.path("loose").properties().forEach(text -> collect(found, text.getKey(), text.getValue()));
        assertThat(found).isEqualTo(texts);
    }

    @Test
    @DisplayName("a text nobody has written is named under untold, with its node")
    void untoldTextsAreNamed() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"), Talk.choice("ask", Answer.builder("yes").build(),
                Answer.builder("no").build()));
        final JsonNode file = TreeText.parseJson(export(dialog, Map.of("n.hello", Map.of("en", "Hi"),
                "n.ask.a.no", Map.of("en", " ")))).getOrThrow(IllegalStateException::new);
        assertThat(file.get("untold").toString())
                .isEqualTo("[{\"node\":\"ask\",\"text\":\"n.ask.a.yes\"},{\"node\":\"ask\",\"text\":\"n.ask.a.no\"}]");
        assertThat(file.get("languages").toString()).isEqualTo("[\"en\"]");
    }

    @Test
    @DisplayName("without Translation the export refuses instead of writing a conversation without its words")
    void refusesWithoutTranslation() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"));
        final FormatContext context = ExportCases.context(List.of(new ProjectDocument<>(DialogApi.TYPE, "d1", "Talk",
                dialog)), TalkServices.playing().without(TranslationApi.STRINGS));
        assertThatThrownBy(() -> FORMAT.write(dialog, context)).isInstanceOf(FormatRefusedException.class)
                .hasMessageContaining("Translation module does not answer");
    }

    @Test
    @DisplayName("a conversation outside the project, or two with one key, are refused")
    void refusesWhatItCannotTellApart() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"));
        assertThatThrownBy(() -> FORMAT.write(dialog)).isInstanceOf(FormatRefusedException.class)
                .hasMessageContaining("not in the project");
        final FormatContext twice = ExportCases.context(List.of(new ProjectDocument<>(DialogApi.TYPE, "d1", "A",
                dialog), new ProjectDocument<>(DialogApi.TYPE, "d2", "B", dialog)), TalkServices.playing()
                .with(Map.of()));
        assertThatThrownBy(() -> FORMAT.write(dialog, twice)).isInstanceOf(FormatRefusedException.class)
                .hasMessageContaining("Two conversations have the key \"talk\"");
    }

    @Test
    @DisplayName("a text kept in two rows is refused with its node, so neither of its words is dropped unseen")
    void refusesATextKeptTwice() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"));
        final FormatContext context = ExportCases.context(List.of(new ProjectDocument<>(DialogApi.TYPE, "d1", "Talk",
                dialog)), TalkServices.playing().with(Map.of("n.hello", Map.of("en", "Hi")), Set.of("n.hello")));

        assertThatThrownBy(() -> FORMAT.write(dialog, context)).isInstanceOf(FormatRefusedException.class)
                .hasMessageContaining("two rows").hasMessageContaining("hello");
    }

    @Test
    @DisplayName("a conversation with texts in a table the person cannot open is refused, and exported otherwise")
    void refusesTextsInAHiddenTable() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"));
        final List<ProjectDocument<?>> documents = List.of(new ProjectDocument<>(DialogApi.TYPE, "d1", "Talk",
                dialog));

        assertThatThrownBy(() -> FORMAT.write(dialog, ExportCases.context(documents, translating(
                HeldElsewhere.HIDDEN)))).isInstanceOf(FormatRefusedException.class)
                .hasMessageContaining("cannot open").hasMessageNotContaining("d1");
        for (final HeldElsewhere held : List.of(HeldElsewhere.NOWHERE, HeldElsewhere.SEEN, HeldElsewhere.TRASHED)) {
            assertThat(FORMAT.write(dialog, ExportCases.context(documents, translating(held)))).isNotNull();
        }
    }

    /**
     * Returns the services of a project whose texts Translation itself hands out, from no table the person may
     * read, and whose tables hold the conversation's texts where the given answer says.
     *
     * @param held where the tables hold texts of the conversation
     * @return the services
     */
    @NotNull
    private static Services translating(@NotNull final HeldElsewhere held) {
        final ServiceCall call = ServiceCall.of("project-1", new ServiceCaller("person-1", DialogApi.ID),
                ProjectDocuments.none()).withElsewhere(held);
        final TranslationStrings strings = Services.of(call, ModuleDefinition.of(new TranslationModule()).services(),
                failure -> {
                    throw new AssertionError(failure.message(), failure.cause());
                }).find(TranslationApi.STRINGS, "^1.0").orElseThrow();
        final Map<ServiceRef<?>, Object> services = new HashMap<>(TalkServices.playing().services());
        services.put(TranslationApi.STRINGS, strings);
        return new TalkServices(services);
    }

    @Test
    @DisplayName("two conversations alike without a key are refused in words that fit, without an empty key")
    void refusesTwoAlikeWithoutAKey() {
        final DialogDocument talk = Talk.dialog(Talk.line("hello"));
        final DialogDocument dialog = new DialogDocument("", talk.note(), talk.cast(), talk.unread(), talk.nodes(),
                talk.unknown());
        final FormatContext twice = ExportCases.context(List.of(new ProjectDocument<>(DialogApi.TYPE, "d1", "A",
                dialog), new ProjectDocument<>(DialogApi.TYPE, "d2", "B", dialog)), TalkServices.playing()
                .with(Map.of()));

        assertThatThrownBy(() -> FORMAT.write(dialog, twice)).isInstanceOf(FormatRefusedException.class)
                .hasMessageContaining("exactly alike").hasMessageNotContaining("\"\"");
    }

    @Test
    @DisplayName("a node set aside without its words is named under untold as well")
    void untoldAsideTextsAreNamed() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"), Talk.line("lost").within(Talk.in("gone",
                "then")));
        final JsonNode file = TreeText.parseJson(export(dialog, Map.of("n.hello", Map.of("en", "Hi"))))
                .getOrThrow(IllegalStateException::new);

        assertThat(file.get("aside").toString()).isEqualTo("[\"lost\"]");
        assertThat(file.get("untold").toString()).isEqualTo("[{\"node\":\"lost\",\"text\":\"n.lost\"}]");
    }

    /**
     * Adds the words of one text as written.
     *
     * @param found where the texts are gathered
     * @param slot  the place of the text
     * @param words the written words, or {@code null} if there are none
     */
    private static void collect(@NotNull final Map<String, Map<String, String>> found, @NotNull final String slot,
                                @Nullable final JsonNode words) {
        if (words == null) {
            return;
        }
        final Map<String, String> each = new HashMap<>();
        words.properties().forEach(word -> each.put(word.getKey(), word.getValue().asString()));
        final Set<String> twice = new HashSet<>(found.keySet());
        assertThat(twice).doesNotContain(slot);
        found.put(slot, each);
    }
}
