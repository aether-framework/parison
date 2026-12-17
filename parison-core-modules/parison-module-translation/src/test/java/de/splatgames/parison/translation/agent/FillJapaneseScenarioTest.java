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

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.StringStatus;
import de.splatgames.parison.translation.api.agent.AddTranslations;
import de.splatgames.parison.translation.api.agent.FindStrings;
import de.splatgames.parison.translation.api.agent.FoundStrings;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.api.agent.WrittenTranslations;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Walks through filling the Japanese column of a table, as an agent allowed only Japanese, reading and adding, does:
 * it reads the untranslated Japanese strings with their English source, writes translations in batches of 50, is
 * stopped once because a teammate translated a string meanwhile, reads again, and finishes. The table ends with a
 * full Japanese column, the teammate's text kept, and nothing outside Japanese changed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FillJapaneseScenarioTest {

    /**
     * How many strings the table has.
     */
    private static final int STRINGS = 140;

    /**
     * The module under test.
     */
    @NotNull
    private final ModuleTester tester = ModuleTester.of(TranslationModule.class);

    @Test
    @DisplayName("an agent allowed only Japanese fills the Japanese column, stopping once for a teammate's change")
    void fillsTheJapaneseColumn() {
        final TranslationTable start = table();
        TranslationTable table = start;
        String jonasEntry = null;
        int refusals = 0;
        int calls = 0;
        while (calls < 20) {
            calls++;
            final FoundStrings missing = this.tester.tool(TranslationAgents.STRINGS_READ)
                    .documents(TranslationToolsTest.document(table))
                    .call(new FindStrings(Optional.empty(), List.of("ja"), List.of(StringStatus.MISSING),
                            Optional.empty(), 50, Optional.empty())).requireOutput();
            if (missing.strings().isEmpty()) {
                break;
            }
            final List<AddTranslations.Item> items = new ArrayList<>();
            for (final FoundStrings.FoundString string : missing.strings()) {
                items.add(new AddTranslations.Item(string.entry(), "ja", string.source(),
                        "訳:" + string.source().orElseThrow()));
            }
            if (jonasEntry == null && calls == 2) {
                // A teammate translates one of the strings between the agent's read and its write.
                jonasEntry = items.get(7).entry();
                table = withJapanese(table, jonasEntry, "ジョナスの訳");
            }
            final ToolRunResult<WrittenTranslations> result = this.tester.tool(TranslationAgents.TRANSLATIONS_ADD)
                    .narrowedTo(TranslationAgents.LANGUAGE, "ja")
                    .documents(TranslationToolsTest.document(table))
                    .call(new AddTranslations(TranslationToolsTest.TABLE, items, Optional.empty()));
            assertThat(result.edits()).extracting(Edit::intent).containsOnly(ToolIntent.ADD);
            if (!result.applied().stored()) {
                refusals++;
                assertThat(result.applied().document(TranslationModule.TABLE, TranslationToolsTest.TABLE))
                        .isEqualTo(table);
                continue;
            }
            final TranslationTable after = TranslationToolsTest.after(result);
            assertThat(result.applied().outOfScope()).isEmpty();
            table = after;
        }

        assertThat(refusals).isEqualTo(1);
        assertThat(calls).isLessThan(20);
        for (final TranslationTable.Entry entry : table.entries()) {
            assertThat(table.state(entry, "ja")).isNotIn(TextState.MISSING, TextState.OUTDATED);
        }
        final String jonas = jonasEntry;
        assertThat(table.entries().stream().filter(entry -> entry.id().equals(jonas)).findFirst().orElseThrow()
                .texts().get("ja").text()).isEqualTo("ジョナスの訳");
        for (final DocumentPath leaf : this.tester.scopes(TranslationModule.TABLE).changedLeaves(start, table)) {
            assertThat(leaf.segments().get(2).name()).isEqualTo("texts");
            assertThat(leaf.segments().get(3).name()).isEqualTo("ja");
        }
        final TranslationTable.Entry first = table.entries().getFirst();
        assertThat(first.texts().get("ja").basis()).contains(TextHash.of(first.texts().get("en").text()));
    }

    /**
     * Makes the table: English and German for every string, Japanese for 40 % of them.
     *
     * @return the table
     */
    @NotNull
    private static TranslationTable table() {
        final List<TranslationTable.Entry> entries = new ArrayList<>();
        for (int index = 0; index < STRINGS; index++) {
            final String english = "Line " + index;
            final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
            texts.put("en", TranslationTable.Text.of(english));
            texts.put("de", TranslationTable.Text.of("Zeile " + index).edited("Zeile " + index,
                    Optional.of(TextHash.of(english)), false));
            if (index % 5 < 2) {
                texts.put("ja", TranslationTable.Text.of("行 " + index).edited("行 " + index,
                        Optional.of(TextHash.of(english)), false));
            }
            entries.add(new TranslationTable.Entry(RandomTables.id(index), "line." + index, texts,
                    Optional.empty()));
        }
        return new TranslationTable("en", List.of("en", "de", "ja"), entries, false, Map.of());
    }

    /**
     * Returns the table after a teammate wrote a Japanese text.
     *
     * @param table the table
     * @param entry the string's id
     * @param text  the text
     * @return the changed table
     */
    @NotNull
    private static TranslationTable withJapanese(@NotNull final TranslationTable table,
                                                 @NotNull final String entry,
                                                 @NotNull final String text) {
        return table.withEntries(table.entries().stream().map(each -> {
            if (!each.id().equals(entry)) {
                return each;
            }
            final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>(each.texts());
            texts.put("ja", TranslationTable.Text.of(text));
            return each.withTexts(texts);
        }).toList());
    }
}
