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

package de.splatgames.parison.translation.table;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.translation.Fixtures;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the state of texts: outdated detection by the source hash, approvals voided by any change, reasons cleared by
 * the next edit, checks and dismissed warnings, earlier source texts, and the new fields of the stored form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextStateTest {

    /**
     * Reads the JSON text of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The hash of {@code Fire!}.
     */
    private static final String FIRE = "685d84c2e78e8ec9";

    /**
     * The hash of {@code Fire}.
     */
    private static final String OLD_FIRE = "c141faa80e43a119";

    /**
     * The hash of {@code Feuer!}.
     */
    private static final String FEUER = "8b374edad9d5fa12";

    @Test
    @DisplayName("derives one state per text, in order of precedence")
    void derivesStates() {
        final TranslationTable table = Fixtures.stateful();
        final TranslationTable.Entry start = table.entries().get(0);
        final TranslationTable.Entry quit = table.entries().get(1);
        final TranslationTable.Entry fire = table.entries().get(2);

        assertThat(table.state(start, "en")).isEqualTo(TextState.DONE);
        assertThat(table.state(start, "de")).isEqualTo(TextState.DONE);
        assertThat(table.state(start, "ja")).isEqualTo(TextState.DRAFT);
        assertThat(table.state(quit, "de")).isEqualTo(TextState.PROBLEM);
        assertThat(table.state(quit, "ja")).isEqualTo(TextState.MISSING);
        assertThat(table.state(fire, "de")).isEqualTo(TextState.REVIEW);
        assertThat(table.state(fire, "ja")).isEqualTo(TextState.OUTDATED);
        assertThatThrownBy(() -> table.state(start, "fr")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The table has no locale fr; its locales are [en, de, ja]");
    }

    @Test
    @DisplayName("an outdated text is outdated before it is a problem, a draft or waiting for review")
    void outdatedWinsOverLaterStates() {
        final TranslationTable.Text draft = text("Feuer  ", Optional.of(OLD_FIRE), true, Optional.empty());

        assertThat(state(draft, "Fire!", true)).isEqualTo(TextState.OUTDATED);
        assertThat(state(draft, "Fire", true)).as("the source changed back").isEqualTo(TextState.PROBLEM);
    }

    @Test
    @DisplayName("detects outdated texts by the hash of the source, and an unknown basis counts as current")
    void detectsOutdatedTexts() {
        assertThat(state(text("Feuer!", Optional.of(FIRE), false, Optional.empty()), "Fire!", false))
                .isEqualTo(TextState.DONE);
        assertThat(state(text("Feuer!", Optional.of(OLD_FIRE), false, Optional.empty()), "Fire!", false))
                .isEqualTo(TextState.OUTDATED);
        assertThat(state(text("Feuer!", Optional.of(FIRE), false, Optional.empty()), "Fire! ", false))
                .as("a trailing space is a change").isEqualTo(TextState.OUTDATED);
        assertThat(state(text("Feuer!", Optional.empty(), false, Optional.empty()), "Fire!", false))
                .isEqualTo(TextState.DONE);
    }

    @Test
    @DisplayName("a translation without a source text is a problem, whatever else it has")
    void translationsWithoutSourceAreProblems() {
        final TranslationTable table = new TranslationTable("en", List.of("en", "de"), List.of(
                new TranslationTable.Entry(Fixtures.START_ID, "a", Fixtures.texts("de", "Hallo"), Optional.empty()),
                new TranslationTable.Entry(Fixtures.QUIT_ID, "b", Fixtures.texts("en", "\t", "de", "Hallo"),
                        Optional.empty())));

        assertThat(table.state(table.entries().get(0), "de")).isEqualTo(TextState.PROBLEM);
        assertThat(table.state(table.entries().get(0), "en")).isEqualTo(TextState.MISSING);
        assertThat(table.state(table.entries().get(1), "de")).as("a blank source").isEqualTo(TextState.PROBLEM);
    }

    @Test
    @DisplayName("an approval holds for exactly the approved text: any change voids it, changing back restores it")
    void approvalIsVoidedByAnyChange() {
        final TranslationTable.Text approved = text("Feuer!", Optional.of(FIRE), false, Optional.of(FEUER));

        assertThat(approved.isApproved()).isTrue();
        assertThat(state(approved, "Fire!", true)).isEqualTo(TextState.DONE);
        for (final String changed : List.of("Feuer", "Feuer! ", "feuer!", "Feuer!\n")) {
            final TranslationTable.Text merged = new TranslationTable.Text(changed, Optional.of(FIRE), false,
                    Optional.of(FEUER), List.of(), Optional.empty(), Map.of());
            assertThat(merged.isApproved()).as(changed).isFalse();
        }
        final TranslationTable.Text edited = approved.edited("Feuer frei!", Optional.of(FIRE), false);
        assertThat(edited.approved()).isEmpty();
        assertThat(state(edited, "Fire!", true)).isEqualTo(TextState.REVIEW);
        assertThat(state(edited, "Fire!", false)).as("without reviews").isEqualTo(TextState.DONE);
        assertThat(approved.edited("Feuer!", Optional.of(FIRE), false).isApproved())
                .as("an edit to the same text is still an edit").isFalse();
    }

    @Test
    @DisplayName("a reason for sending a text back stays until the next edit, which clears it")
    void returnedIsClearedByTheNextEdit() {
        final TranslationTable.Text returned = new TranslationTable.Text("Feuer!", Optional.of(FIRE), true,
                Optional.empty(), List.of("punctuation"), Optional.of("Mira shouts; keep it short"),
                Map.of("origin", JsonNodeOps.INSTANCE.createString("vendor")));

        assertThat(returned.returned()).hasValue("Mira shouts; keep it short");
        assertThat(state(returned, "Fire!", true)).isEqualTo(TextState.DRAFT);
        final TranslationTable.Text edited = returned.edited("Feuer frei!", Optional.of(FIRE), true);
        assertThat(edited.returned()).isEmpty();
        assertThat(edited.draft()).isTrue();
        assertThat(edited.dismissed()).containsExactly("punctuation");
        assertThat(edited.unknownFields()).containsOnlyKeys("origin");
        assertThat(new TranslationTable.Text("a", Optional.empty(), false, Optional.empty(), List.of(),
                Optional.of(""), Map.of()).returned()).as("an empty reason is none").isEmpty();
    }

    @Test
    @DisplayName("a dismissed warning no longer makes a problem; an error cannot be dismissed")
    void dismissesWarnings() {
        final TranslationTable.Text plain = text("Feuer", Optional.of(FIRE), false, Optional.empty());
        final TranslationTable.Text dismissed = new TranslationTable.Text("Feuer", Optional.of(FIRE), false,
                Optional.empty(), List.of("punctuation"), Optional.empty(), Map.of());
        final TranslationTable.Text unknownId = new TranslationTable.Text("Feuer", Optional.of(FIRE), false,
                Optional.empty(), List.of("someFutureCheck"), Optional.empty(), Map.of());
        final TranslationTable.Text error = new TranslationTable.Text("Feuer {x}", Optional.of(FIRE), false,
                Optional.empty(), List.of("placeholderExtra", "punctuation"), Optional.empty(), Map.of());

        assertThat(state(plain, "Fire!", false)).isEqualTo(TextState.PROBLEM);
        assertThat(state(dismissed, "Fire!", false)).isEqualTo(TextState.DONE);
        assertThat(state(unknownId, "Fire!", false)).isEqualTo(TextState.PROBLEM);
        assertThat(state(error, "Fire!", false)).isEqualTo(TextState.PROBLEM);
    }

    @Test
    @DisplayName("checks a source text only for its length, as a warning that can be dismissed")
    void checksSourceTexts() {
        final TranslationTable table = new TranslationTable("en", List.of("en", "de"), List.of(
                new TranslationTable.Entry(Fixtures.START_ID, "a", Fixtures.texts("en", "Too long", "de", "Zu"),
                        Optional.empty(), Optional.empty(), OptionalInt.of(3), Map.of(), Map.of())));
        final TranslationTable.Entry entry = table.entries().getFirst();

        assertThat(table.checks(entry, "en")).containsExactly(new TranslationChecks.Finding(
                TranslationChecks.Check.MAX_LENGTH, TranslationChecks.Severity.WARNING));
        assertThat(table.state(entry, "en")).isEqualTo(TextState.PROBLEM);
        assertThat(table.checks(entry, "de")).isEmpty();
        assertThat(table.state(entry, "de")).isEqualTo(TextState.DONE);
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>(entry.texts());
        texts.put("en", new TranslationTable.Text("Too long", Optional.empty(), false, Optional.empty(),
                List.of("maxLength"), Optional.empty(), Map.of()));
        final TranslationTable dismissed = table.withEntries(List.of(entry.withTexts(texts)));
        assertThat(dismissed.state(dismissed.entries().getFirst(), "en")).isEqualTo(TextState.DONE);
    }

    @Test
    @DisplayName("maps every state to the shell's progress state")
    void mapsToProgressStates() {
        assertThat(TextState.MISSING.progressState()).isEqualTo(ProgressState.MISSING);
        assertThat(TextState.OUTDATED.progressState()).isEqualTo(ProgressState.ATTENTION);
        assertThat(TextState.PROBLEM.progressState()).isEqualTo(ProgressState.PROBLEM);
        assertThat(TextState.DRAFT.progressState()).isEqualTo(ProgressState.IN_PROGRESS);
        assertThat(TextState.REVIEW.progressState()).isEqualTo(ProgressState.IN_PROGRESS);
        assertThat(TextState.DONE.progressState()).isEqualTo(ProgressState.DONE);
    }

    @Test
    @DisplayName("keeps exactly the earlier sources a translation refers to, in their order")
    void prunesEarlierSources() {
        final Map<String, String> earlier = new LinkedHashMap<>();
        earlier.put(OLD_FIRE, "Fire");
        earlier.put(FIRE, "Fire!");
        earlier.put("0000000000000000", "Nobody");
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
        texts.put("en", TranslationTable.Text.of("Fire!"));
        texts.put("de", text("Feuer", Optional.of(OLD_FIRE), false, Optional.empty()));
        texts.put("ja", text("火", Optional.of(FIRE), false, Optional.empty()));
        final TranslationTable table = new TranslationTable("en", List.of("en", "de", "ja"), List.of(
                new TranslationTable.Entry(Fixtures.START_ID, "a", texts, Optional.empty(), Optional.empty(),
                        OptionalInt.empty(), earlier, Map.of())));

        assertThat(table.entries().getFirst().earlierSources()).containsExactly(Map.entry(OLD_FIRE, "Fire"));
        assertThat(table.sourceHash(table.entries().getFirst())).hasValue(FIRE);
    }

    @Test
    @DisplayName("refuses a basis on the source text, hashes that are no hashes, and bad speakers and lengths")
    void refusesBrokenStates() {
        final Map<String, TranslationTable.Text> texts = Map.of("en", text("Fire!", Optional.of(FIRE), false,
                Optional.empty()));

        assertThatThrownBy(() -> new TranslationTable("en", List.of("en"), List.of(new TranslationTable.Entry(
                Fixtures.START_ID, "a", texts, Optional.empty())))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The source text of the key a has a basis; only a translation is written against a "
                        + "source");
        assertThatThrownBy(() -> text("x", Optional.of("685D84C2E78E8EC9"), false, Optional.empty()))
                .hasMessage("Invalid hash \"685D84C2E78E8EC9\" as basis; a hash is 16 characters 0-9 and a-f");
        assertThatThrownBy(() -> text("x", Optional.empty(), false, Optional.of("abc")))
                .hasMessage("Invalid hash \"abc\" as approval; a hash is 16 characters 0-9 and a-f");
        assertThatThrownBy(() -> entry(Optional.of("Mira\n"), OptionalInt.empty(), Map.of()))
                .hasMessage("Invalid speaker \"Mira\n\" of key a; use 1 to 100 characters without control "
                        + "characters");
        assertThat(entry(Optional.of("s".repeat(100)), OptionalInt.empty(), Map.of()).speaker()).isPresent();
        assertThat(entry(Optional.of(""), OptionalInt.empty(), Map.of()).speaker()).isEmpty();
        assertThatThrownBy(() -> entry(Optional.empty(), OptionalInt.of(0), Map.of()))
                .hasMessage("Invalid maxLength 0 of key a; use a whole number from 1 to 10000");
        assertThatThrownBy(() -> entry(Optional.empty(), OptionalInt.of(10_001), Map.of()))
                .hasMessage("Invalid maxLength 10001 of key a; use a whole number from 1 to 10000");
        assertThat(entry(Optional.empty(), OptionalInt.of(1), Map.of()).maxLength()).hasValue(1);
        assertThat(entry(Optional.empty(), OptionalInt.of(10_000), Map.of()).maxLength()).hasValue(10_000);
        assertThatThrownBy(() -> entry(Optional.empty(), OptionalInt.empty(), Map.of("Fire", "Fire")))
                .hasMessage("Invalid hash \"Fire\" as earlier source of key a; a hash is 16 characters 0-9 and a-f");
        assertThatThrownBy(() -> new TranslationTable.Text("x", Optional.empty(), false, Optional.empty(),
                List.of(), Optional.empty(), Map.of("basis", JsonNodeOps.INSTANCE.createString(FIRE))))
                .hasMessage("Text reads the field basis itself; it cannot be an unknown field");
    }

    @Test
    @DisplayName("stores the new fields only when present, and reads false, empty and absent values alike")
    void storesTheNewFields() {
        final String stored = "{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],\"entries\":[{\"id\":\""
                + Fixtures.START_ID + "\",\"key\":\"a\",\"texts\":{\"en\":{\"text\":\"Fire!\"},\"de\":{\"text\":"
                + "\"Feuer!\",\"basis\":\"" + FIRE + "\",\"draft\":false,\"dismissed\":[],\"returned\":\"\","
                + "\"future\":1}},\"speaker\":\"\",\"earlierSources\":{}}],\"review\":false}";
        final TranslationTable table = TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, MAPPER.readTree(stored))
                .getOrThrow(AssertionError::new);

        assertThat(MAPPER.writeValueAsString(TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table)
                .getOrThrow(AssertionError::new))).isEqualTo("{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],"
                + "\"entries\":[{\"id\":\"" + Fixtures.START_ID + "\",\"key\":\"a\",\"texts\":{\"en\":{\"text\":"
                + "\"Fire!\"},\"de\":{\"text\":\"Feuer!\",\"basis\":\"" + FIRE + "\",\"future\":1}}}]}");
        final TranslationTable full = Fixtures.stateful();
        assertThat(MAPPER.writeValueAsString(TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, full)
                .getOrThrow(AssertionError::new))).contains("\"review\":true")
                .contains("\"ja\":{\"text\":\"スタート\",\"basis\":\"e4bb9f1ece9af926\",\"draft\":true,"
                        + "\"returned\":\"Use the katakana of the logo\",\"origin\":\"vendor\"}")
                .contains("\"note\":\"Main menu button\",\"maxLength\":12}")
                .contains("\"speaker\":\"Mira\",\"earlierSources\":{\"" + OLD_FIRE + "\":\"Fire\"}}");
        assertThat(TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, TranslationTable.CODEC.encodeStart(
                JsonNodeOps.INSTANCE, full).getOrThrow(AssertionError::new)).result()).hasValue(full);
    }

    /**
     * Returns the state of a German text against an English source in a table of one entry.
     *
     * @param text   the German text
     * @param source the English source text
     * @param review whether the table asks for reviews
     * @return the state of the German text
     */
    @NotNull
    private static TextState state(@NotNull final TranslationTable.Text text,
                                   @NotNull final String source,
                                   final boolean review) {
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
        texts.put("en", TranslationTable.Text.of(source));
        texts.put("de", text);
        final TranslationTable table = new TranslationTable("en", List.of("en", "de"), List.of(
                new TranslationTable.Entry(Fixtures.START_ID, "a", texts, Optional.empty())), review, Map.of());
        return table.state(table.entries().getFirst(), "de");
    }

    /**
     * Returns a text without dismissed warnings, reason and unknown fields.
     *
     * @param text     the text
     * @param basis    the basis
     * @param draft    whether it is a draft
     * @param approved the approval
     * @return the text
     */
    @NotNull
    private static TranslationTable.Text text(@NotNull final String text,
                                              @NotNull final Optional<String> basis,
                                              final boolean draft,
                                              @NotNull final Optional<String> approved) {
        return new TranslationTable.Text(text, basis, draft, approved, List.of(), Optional.empty(), Map.of());
    }

    /**
     * Returns an entry with the key {@code a} and the given new fields.
     *
     * @param speaker        the speaker
     * @param maxLength      the maximum length
     * @param earlierSources the earlier sources
     * @return the entry
     */
    @NotNull
    private static TranslationTable.Entry entry(@NotNull final Optional<String> speaker,
                                                @NotNull final OptionalInt maxLength,
                                                @NotNull final Map<String, String> earlierSources) {
        return new TranslationTable.Entry(Fixtures.START_ID, "a", Map.of(), Optional.empty(), speaker, maxLength,
                earlierSources, Map.of());
    }
}
