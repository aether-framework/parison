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

package de.splatgames.parison.translation.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.AppliedEdits;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRun;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.SpeakerRef;
import de.splatgames.parison.translation.api.StringStatus;
import de.splatgames.parison.translation.api.agent.AddStrings;
import de.splatgames.parison.translation.api.agent.AddTranslations;
import de.splatgames.parison.translation.api.agent.AddedStrings;
import de.splatgames.parison.translation.api.agent.ChangeTranslations;
import de.splatgames.parison.translation.api.agent.FindStrings;
import de.splatgames.parison.translation.api.agent.FoundStrings;
import de.splatgames.parison.translation.api.agent.ReviewTranslations;
import de.splatgames.parison.translation.api.agent.ReviewTranslations.Verdict;
import de.splatgames.parison.translation.api.agent.ReviewedTranslations;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.api.agent.WrittenTranslations;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the Translation module's tools on fixture tables the way the server applies their edits: reading with
 * filters and pages, filling missing texts, changing texts against what they replace, reviewing, adding strings, and
 * refusing every write that lands on a value the agent did not read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationToolsTest {

    /**
     * The id of the fixture table.
     */
    @NotNull
    static final String TABLE = "t1";

    /**
     * The module under test.
     */
    @NotNull
    private final ModuleTester tester = ModuleTester.of(TranslationModule.class);

    /**
     * Wraps a table as the fixture document {@value #TABLE}.
     *
     * @param table the table
     * @return the document
     */
    @NotNull
    static ProjectDocument<TranslationTable> document(@NotNull final TranslationTable table) {
        return new ProjectDocument<>(TranslationModule.TABLE, TABLE, "Dialog", table);
    }

    /**
     * Returns the table after the host applied a call, or the fixture when it refused it.
     *
     * @param result the call's result
     * @return the table
     */
    @NotNull
    static TranslationTable after(@NotNull final ToolRunResult<?> result) {
        return result.applied().document(TranslationModule.TABLE, TABLE);
    }

    @Test
    @DisplayName("the module offers six tools, each with the intent its edits need and the language scope")
    void declaresTools() {
        final ModuleDefinition definition = this.tester.definition();

        assertThat(definition.tools()).extracting(tool -> tool.ref().id(), tool -> tool.intent())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("core.translation.strings_read", ToolIntent.READ),
                        org.assertj.core.groups.Tuple.tuple("core.translation.document_texts_read",
                                ToolIntent.READ),
                        org.assertj.core.groups.Tuple.tuple("core.translation.strings_add", ToolIntent.ADD),
                        org.assertj.core.groups.Tuple.tuple("core.translation.translations_add", ToolIntent.ADD),
                        org.assertj.core.groups.Tuple.tuple("core.translation.translations_change",
                                ToolIntent.CHANGE),
                        org.assertj.core.groups.Tuple.tuple("core.translation.translations_review",
                                ToolIntent.CHANGE));
        assertThat(definition.tool(TranslationAgents.TRANSLATIONS_ADD).orElseThrow().scopes())
                .containsExactly(TranslationAgents.LANGUAGE);
    }

    @Test
    @DisplayName("strings_read finds what is left to translate in one language, with the source each was written from")
    void readsUntranslated() {
        final FoundStrings found = this.tester.tool(TranslationAgents.STRINGS_READ)
                .documents(document(Fixtures.stateful()))
                .call(new FindStrings(Optional.empty(), List.of("ja"), List.of(StringStatus.MISSING,
                        StringStatus.OUTDATED), Optional.empty(), 50, Optional.empty())).requireOutput();

        assertThat(found.tables()).containsExactly(new FoundStrings.Table(TABLE, "Dialog", "en",
                List.of("en", "de", "ja"), true));
        assertThat(found.strings()).extracting(FoundStrings.FoundString::key)
                .containsExactly("menu.quit", "dialog.fire");
        assertThat(found.strings().getFirst().texts()).containsExactly(new FoundStrings.Text("ja", Optional.empty(),
                StringStatus.MISSING, Optional.empty(), Optional.empty(), List.of()));
        final FoundStrings.FoundString fire = found.strings().getLast();
        assertThat(fire.source()).contains("Fire!");
        assertThat(fire.speaker()).contains("Mira");
        assertThat(fire.texts()).containsExactly(new FoundStrings.Text("ja", Optional.of("火を灯せ"),
                StringStatus.OUTDATED, Optional.of("Fire"), Optional.empty(), List.of("punctuation")));
        assertThat(found.next()).isEmpty();
    }

    @Test
    @DisplayName("strings_read pages through every string exactly once, and filters by text ignoring case")
    void readsInPages() {
        final List<String> keys = new ArrayList<>();
        Optional<String> after = Optional.empty();
        int pages = 0;
        do {
            final FoundStrings page = this.tester.tool(TranslationAgents.STRINGS_READ)
                    .documents(document(Fixtures.stateful()))
                    .call(new FindStrings(Optional.of(TABLE), List.of(), List.of(), Optional.empty(), 2, after))
                    .requireOutput();
            page.strings().forEach(string -> keys.add(string.key()));
            after = page.next();
            pages++;
        } while (after.isPresent() && pages < 10);

        assertThat(keys).containsExactly("menu.start", "menu.quit", "dialog.fire");
        assertThat(pages).isEqualTo(2);
        assertThat(this.tester.tool(TranslationAgents.STRINGS_READ).documents(document(Fixtures.stateful()))
                .call(new FindStrings(Optional.empty(), List.of("de"), List.of(), Optional.of("FEUER"), 10,
                        Optional.empty())).requireOutput().strings())
                .extracting(FoundStrings.FoundString::key).containsExactly("dialog.fire");
    }

    @Test
    @DisplayName("strings_read names an unknown table and a language the table does not have")
    void readRefusesUnknownPlaces() {
        assertThat(this.tester.tool(TranslationAgents.STRINGS_READ).documents(document(Fixtures.stateful()))
                .call(new FindStrings(Optional.of("nope"), List.of(), List.of(), Optional.empty(), 10,
                        Optional.empty())).failure()).contains("nope").contains("strings_read");
        assertThat(this.tester.tool(TranslationAgents.STRINGS_READ).documents(document(Fixtures.stateful()))
                .call(new FindStrings(Optional.of(TABLE), List.of("fr"), List.of(), Optional.empty(), 10,
                        Optional.empty())).failure()).contains("fr").contains("en, de, ja");
    }

    @Test
    @DisplayName("translations_add fills a missing text, written from the source it names, and changes nothing else")
    void addsMissingText() {
        final ToolRunResult<WrittenTranslations> result = this.tester.tool(TranslationAgents.TRANSLATIONS_ADD)
                .documents(document(Fixtures.stateful()))
                .call(new AddTranslations(TABLE, List.of(new AddTranslations.Item(Fixtures.QUIT_ID, "ja",
                        Optional.of("Quit"), "終了")), Optional.empty()));

        assertThat(result.requireOutput()).isEqualTo(new WrittenTranslations(1, 0, List.of()));
        result.applied().assertStored();
        final TranslationTable after = after(result);
        final TranslationTable.Entry quit = after.entries().get(1);
        assertThat(quit.texts().get("ja").text()).isEqualTo("終了");
        assertThat(quit.texts().get("ja").basis()).contains(TextHash.of("Quit"));
        assertThat(after.state(quit, "ja")).isEqualTo(TextState.REVIEW);
        assertThat(this.tester.scopes(TranslationModule.TABLE).changedLeaves(Fixtures.stateful(), after))
                .allMatch(path -> path.toString()
                .startsWith("/entries/{" + Fixtures.QUIT_ID + "}/texts/ja/"));
    }

    @Test
    @DisplayName("translations_add never replaces a text that arrived meanwhile; the same text again changes nothing")
    void addNeverReplaces() {
        final AppliedEdits stale = this.tester.tool(TranslationAgents.TRANSLATIONS_ADD)
                .documents(document(Fixtures.stateful()))
                .call(new AddTranslations(TABLE, List.of(
                        new AddTranslations.Item(Fixtures.QUIT_ID, "ja", Optional.of("Quit"), "終了"),
                        new AddTranslations.Item(Fixtures.START_ID, "ja", Optional.of("Start"), "開始")),
                        Optional.empty())).applied();
        final ToolRunResult<WrittenTranslations> again = this.tester.tool(TranslationAgents.TRANSLATIONS_ADD)
                .documents(document(Fixtures.stateful()))
                .call(new AddTranslations(TABLE, List.of(new AddTranslations.Item(Fixtures.START_ID, "ja",
                        Optional.of("Start"), "スタート")), Optional.empty()));

        assertThat(stale.stored()).isFalse();
        assertThat(stale.refused()).hasSize(1);
        assertThat(stale.document(TranslationModule.TABLE, TABLE)).isEqualTo(Fixtures.stateful());
        assertThat(again.requireOutput()).isEqualTo(new WrittenTranslations(0, 1, List.of()));
        assertThat(again.edits()).isEmpty();
    }

    @Test
    @DisplayName("a translation written from an earlier source is kept as outdated, with that source as its origin")
    void addFromEarlierSource() {
        final ToolRunResult<WrittenTranslations> result = this.tester.tool(TranslationAgents.TRANSLATIONS_ADD)
                .documents(document(Fixtures.stateful()))
                .call(new AddTranslations(TABLE, List.of(new AddTranslations.Item(Fixtures.QUIT_ID, "ja",
                        Optional.of("Exit"), "出口")), Optional.of(true)));

        assertThat(result.requireOutput().problems()).containsExactly(new WrittenTranslations.Problem(
                Fixtures.QUIT_ID, "ja", List.of("outdated")));
        final TranslationTable after = after(result);
        final TranslationTable.Entry quit = after.entries().get(1);
        assertThat(after.state(quit, "ja")).isEqualTo(TextState.OUTDATED);
        assertThat(quit.texts().get("ja").draft()).isTrue();
        assertThat(quit.earlierSources()).containsEntry(TextHash.of("Exit"), "Exit");
    }

    @Test
    @DisplayName("an unknown string, a foreign language, a missing source or a doubled item fails the whole call")
    void addFailsForBadItems() {
        final ToolRunResult<WrittenTranslations> result = this.tester.tool(TranslationAgents.TRANSLATIONS_ADD)
                .documents(document(Fixtures.stateful()))
                .call(new AddTranslations(TABLE, List.of(
                        new AddTranslations.Item("019a0000-0000-7000-8000-0000000000ff", "ja", Optional.of("x"), "y"),
                        new AddTranslations.Item(Fixtures.QUIT_ID, "fr", Optional.of("Quit"), "Quitter"),
                        new AddTranslations.Item(Fixtures.QUIT_ID, "ja", Optional.empty(), "終了"),
                        new AddTranslations.Item(Fixtures.FIRE_ID, "de", Optional.of("Fire!"), " "),
                        new AddTranslations.Item(Fixtures.QUIT_ID, "ja", Optional.of("Quit"), "終了")),
                        Optional.empty()));

        assertThat(result.failure()).contains("0000000000ff").contains("fr").contains("source")
                .contains("blank").contains("twice");
        assertThat(result.edits()).isEmpty();
        assertThat(this.tester.tool(TranslationAgents.TRANSLATIONS_ADD).call(new AddTranslations("nope",
                List.of(), Optional.empty())).failure()).contains("nope");
    }

    @Test
    @DisplayName("translations_change replaces against the text read, voids the approval, keeps dismissed warnings")
    void changesAgainstWhatItReplaces() {
        final ToolRunResult<WrittenTranslations> result = this.tester.tool(TranslationAgents.TRANSLATIONS_CHANGE)
                .documents(document(Fixtures.stateful()))
                .call(new ChangeTranslations(TABLE, List.of(
                        new ChangeTranslations.Item(Fixtures.START_ID, "de", Optional.of("Starten"),
                                Optional.of("Start"), "Los"),
                        new ChangeTranslations.Item(Fixtures.FIRE_ID, "ja", Optional.of("火を灯せ"),
                                Optional.of("Fire!"), "撃て！"),
                        new ChangeTranslations.Item(Fixtures.FIRE_ID, "de", Optional.of("Feuer"),
                                Optional.of("Fire!"), "Feuer!")),
                        Optional.empty()));

        assertThat(result.requireOutput().proposed()).isEqualTo(3);
        final TranslationTable after = after(result);
        final TranslationTable.Entry start = after.entries().getFirst();
        assertThat(start.texts().get("de").text()).isEqualTo("Los");
        assertThat(start.texts().get("de").approved()).isEmpty();
        final TranslationTable.Entry fire = after.entries().getLast();
        assertThat(after.state(fire, "ja")).isNotEqualTo(TextState.OUTDATED);
        assertThat(fire.texts().get("de").dismissed()).containsExactly("punctuation");
        assertThat(fire.earlierSources()).isEmpty();
    }

    @Test
    @DisplayName("a change whose replaced text is no longer stored is refused, and nothing of the call is stored")
    void refusesStaleChanges() {
        final AppliedEdits applied = this.tester.tool(TranslationAgents.TRANSLATIONS_CHANGE)
                .documents(document(Fixtures.stateful()))
                .call(new ChangeTranslations(TABLE, List.of(
                        new ChangeTranslations.Item(Fixtures.START_ID, "de", Optional.of("Starten"),
                                Optional.of("Start"), "Los"),
                        new ChangeTranslations.Item(Fixtures.FIRE_ID, "de", Optional.of("Schwert"),
                                Optional.of("Fire!"), "Klinge"),
                        new ChangeTranslations.Item(Fixtures.QUIT_ID, "ja", Optional.of("終了"),
                                Optional.of("Quit"), "やめる")),
                        Optional.empty())).applied();

        assertThat(applied.stored()).isFalse();
        assertThat(applied.refused()).hasSize(2);
        assertThat(applied.document(TranslationModule.TABLE, TABLE)).isEqualTo(Fixtures.stateful());
    }

    @Test
    @DisplayName("changing a source text outdates its translations and keeps the old source for them")
    void changingTheSourceOutdates() {
        final ToolRun<ChangeTranslations, WrittenTranslations> run = this.tester
                .tool(TranslationAgents.TRANSLATIONS_CHANGE).documents(document(Fixtures.stateful()));
        final ChangeTranslations call = new ChangeTranslations(TABLE, List.of(
                new ChangeTranslations.Item(Fixtures.FIRE_ID, "en", Optional.of("Fire!"), Optional.empty(),
                        "Fire now!"),
                new ChangeTranslations.Item(Fixtures.QUIT_ID, "en", Optional.of("Quit"), Optional.empty(), "Exit")),
                Optional.empty());
        final ToolRunResult<WrittenTranslations> result = run.call(call);

        final TranslationTable after = after(result);
        final TranslationTable.Entry quit = after.entries().get(1);
        final TranslationTable.Entry fire = after.entries().getLast();
        assertThat(after.state(fire, "de")).isEqualTo(TextState.OUTDATED);
        assertThat(after.state(fire, "ja")).isEqualTo(TextState.OUTDATED);
        assertThat(fire.earlierSources()).containsEntry(TextHash.of("Fire!"), "Fire!")
                .containsEntry(TextHash.of("Fire"), "Fire");
        assertThat(after.state(quit, "de")).isEqualTo(TextState.OUTDATED);
        assertThat(quit.earlierSources()).containsExactly(Map.entry(TextHash.of("Quit"), "Quit"));
        assertThat(run.narrowedTo(TranslationAgents.LANGUAGE, "en").call(call).applied().outOfScope())
                .as("a basis-less translation is outdated, which touches its language").isNotEmpty();
        assertThat(run.narrowedTo(TranslationAgents.LANGUAGE, "en", "de", "ja").call(call).applied().outOfScope())
                .isEmpty();
    }

    @Test
    @DisplayName("translations_review approves against the source read, sends back with a reason, refuses stale texts")
    void reviews() {
        final ToolRunResult<ReviewedTranslations> result = this.tester.tool(TranslationAgents.TRANSLATIONS_REVIEW)
                .documents(document(Fixtures.stateful()))
                .call(new ReviewTranslations(TABLE, List.of(
                        new ReviewTranslations.Item(Fixtures.START_ID, "ja", "スタート", Verdict.APPROVE,
                                Optional.of("Start"), Optional.empty()),
                        new ReviewTranslations.Item(Fixtures.FIRE_ID, "de", "Feuer", Verdict.SEND_BACK,
                                Optional.empty(), Optional.of("Keep the exclamation mark")),
                        new ReviewTranslations.Item(Fixtures.START_ID, "de", "Starten", Verdict.APPROVE,
                                Optional.of("Start"), Optional.empty()))));

        assertThat(result.requireOutput()).isEqualTo(new ReviewedTranslations(1, 1, 1));
        final TranslationTable after = after(result);
        final TranslationTable.Entry start = after.entries().getFirst();
        assertThat(start.texts().get("ja").isApproved()).isTrue();
        assertThat(start.texts().get("ja").draft()).isFalse();
        assertThat(start.texts().get("ja").returned()).isEmpty();
        assertThat(start.texts().get("ja").unknownFields()).containsKey("origin");
        final TranslationTable.Text fire = after.entries().getLast().texts().get("de");
        assertThat(fire.draft()).isTrue();
        assertThat(fire.returned()).contains("Keep the exclamation mark");
        final AppliedEdits stale = this.tester.tool(TranslationAgents.TRANSLATIONS_REVIEW)
                .documents(document(Fixtures.stateful()))
                .call(new ReviewTranslations(TABLE, List.of(new ReviewTranslations.Item(Fixtures.FIRE_ID, "de",
                        "Feuer!", Verdict.APPROVE, Optional.of("Fire!"), Optional.empty())))).applied();
        assertThat(stale.stored()).isFalse();
    }

    @Test
    @DisplayName("source texts are not reviewed, and approving needs the source the translation was judged against")
    void reviewFailsForBadItems() {
        assertThat(this.tester.tool(TranslationAgents.TRANSLATIONS_REVIEW).documents(document(Fixtures.stateful()))
                .call(new ReviewTranslations(TABLE, List.of(
                        new ReviewTranslations.Item(Fixtures.START_ID, "en", "Start", Verdict.APPROVE,
                                Optional.empty(), Optional.empty()),
                        new ReviewTranslations.Item(Fixtures.START_ID, "ja", "スタート", Verdict.APPROVE,
                                Optional.empty(), Optional.empty())))).failure())
                .contains("source language").contains("source text");
    }

    @Test
    @DisplayName("strings_add appends new strings with their translations, and leaves keys the table has alone")
    void addsStrings() {
        final ToolRun<AddStrings, AddedStrings> run = this.tester.tool(TranslationAgents.STRINGS_ADD)
                .documents(document(Fixtures.stateful()));
        final AddStrings call = new AddStrings(TABLE, List.of(
                new AddStrings.NewString("dialog.water", "Water!", Optional.of("Mira shouts"), Optional.of("Mira"),
                        Optional.of(12), Map.of("de", "Wasser!")),
                new AddStrings.NewString("menu.quit", "Quit", Optional.empty(), Optional.empty(), Optional.empty(),
                        Map.of())));
        final ToolRunResult<AddedStrings> result = run.call(call);

        assertThat(result.requireOutput().skipped()).containsExactly("menu.quit");
        assertThat(result.requireOutput().added()).extracting(AddedStrings.Added::key).containsExactly("dialog.water");
        final TranslationTable after = after(result);
        final TranslationTable.Entry water = after.entries().getLast();
        assertThat(water.id()).isEqualTo(result.requireOutput().added().getFirst().entry());
        assertThat(water.key()).isEqualTo("dialog.water");
        assertThat(water.maxLength()).hasValue(12);
        assertThat(after.state(water, "de")).isNotEqualTo(TextState.OUTDATED).isNotEqualTo(TextState.MISSING);
        assertThat(run.narrowedTo(TranslationAgents.LANGUAGE, "en", "de", "ja").call(call).applied().outOfScope())
                .as("adding a string touches the language scope as a whole").isNotEmpty();
        assertThat(result.applied().touched().whole()).contains(TranslationAgents.LANGUAGE.id());
        assertThat(this.tester.tool(TranslationAgents.STRINGS_ADD).documents(document(Fixtures.stateful()))
                .call(new AddStrings(TABLE, List.of(new AddStrings.NewString("bad key", "x", Optional.empty(),
                        Optional.empty(), Optional.empty(), Map.of("ja", "y", "en", "z"))))).failure())
                .contains("bad key");
    }

    @Test
    @DisplayName("someone narrowed to Japanese may fill and fix Japanese, and every other write of theirs is refused")
    void narrowedWriters() {
        final ToolRunResult<WrittenTranslations> japanese = this.tester.tool(TranslationAgents.TRANSLATIONS_CHANGE)
                .narrowedTo(TranslationAgents.LANGUAGE, "ja")
                .documents(document(Fixtures.stateful()))
                .call(new ChangeTranslations(TABLE, List.of(
                        new ChangeTranslations.Item(Fixtures.FIRE_ID, "ja", Optional.of("火を灯せ"),
                                Optional.of("Fire!"), "撃て！"),
                        new ChangeTranslations.Item(Fixtures.QUIT_ID, "ja", Optional.empty(),
                                Optional.of("Quit"), "終了")),
                        Optional.empty()));
        final ToolRunResult<WrittenTranslations> german = this.tester.tool(TranslationAgents.TRANSLATIONS_CHANGE)
                .narrowedTo(TranslationAgents.LANGUAGE, "ja")
                .documents(document(Fixtures.stateful()))
                .call(new ChangeTranslations(TABLE, List.of(new ChangeTranslations.Item(Fixtures.QUIT_ID, "de",
                        Optional.of("Beenden  "), Optional.of("Quit"), "Beenden")), Optional.empty()));

        assertThat(japanese.applied().assertStored().outOfScope()).isEmpty();
        assertThat(german.applied().assertStored().outOfScope())
                .containsExactly(DocumentPath.parse("/entries/{" + Fixtures.QUIT_ID + "}/texts/de/text"),
                        DocumentPath.parse("/entries/{" + Fixtures.QUIT_ID + "}/texts/de/basis"));
    }

    @Test
    @DisplayName("strings_add stores the speaker document beside the typed name, and strings_read reports both")
    void addsAndReadsSpeakerRefs() {
        final ToolRunResult<AddedStrings> added = this.tester.tool(TranslationAgents.STRINGS_ADD)
                .documents(document(Fixtures.stateful()))
                .call(new AddStrings(TABLE, List.of(new AddStrings.NewString("dialog.water", "Water!",
                        Optional.empty(), Optional.of("Mira"), Optional.of("char-mira"), Optional.empty(),
                        Map.of()))));
        final TranslationTable after = after(added);
        final TranslationTable.Entry water = after.entries().getLast();

        assertThat(water.speaker()).contains("Mira");
        assertThat(water.speakerRef()).contains(SpeakerRef.of("char-mira"));
        final FoundStrings found = this.tester.tool(TranslationAgents.STRINGS_READ)
                .documents(document(after))
                .call(new FindStrings(Optional.of(TABLE), List.of(), List.of(), Optional.of("Water"), 10,
                        Optional.empty())).requireOutput();
        assertThat(found.strings()).singleElement().satisfies(string -> {
            assertThat(string.speaker()).contains("Mira");
            assertThat(string.speakerRef()).contains("char-mira");
        });
    }

    @Test
    @DisplayName("strings_add refuses a speaker document without the speaker's name, and an old call still works")
    void refusesNamelessSpeakerRefs() {
        assertThat(this.tester.tool(TranslationAgents.STRINGS_ADD).documents(document(Fixtures.stateful()))
                .call(new AddStrings(TABLE, List.of(new AddStrings.NewString("dialog.water", "Water!",
                        Optional.empty(), Optional.empty(), Optional.of("char-mira"), Optional.empty(),
                        Map.of())))).failure())
                .contains("speakerRef").contains("dialog.water");
        final ToolRunResult<AddedStrings> old = this.tester.tool(TranslationAgents.STRINGS_ADD)
                .documents(document(Fixtures.stateful()))
                .call(new AddStrings(TABLE, List.of(new AddStrings.NewString("dialog.water", "Water!",
                        Optional.empty(), Optional.of("Mira"), Optional.empty(), Map.of()))));
        assertThat(after(old).entries().getLast().speakerRef()).isEmpty();
        assertThat(after(old).entries().getLast().speaker()).contains("Mira");
    }
}
