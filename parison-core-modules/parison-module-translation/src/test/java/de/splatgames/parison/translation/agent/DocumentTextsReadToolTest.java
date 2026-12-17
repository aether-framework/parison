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

import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.translation.AsideRows;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.agent.FindDocumentTexts;
import de.splatgames.parison.translation.api.agent.FoundDocumentTexts;
import de.splatgames.parison.translation.api.agent.FoundStrings;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The tool that lists the rows one document owns: it finds exactly that document's rows, marks the rows of a trashed
 * owner, returns only the asked languages, and finds nothing for a document that owns no rows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentTextsReadToolTest {

    /**
     * Runs the module's tools.
     */
    @NotNull
    private static final ModuleTester TESTER = ModuleTester.of(TranslationModule.class);

    /**
     * The document the fixture's owned row belongs to.
     */
    @NotNull
    private static final String OWNER = "character-of-" + Fixtures.FIRE_ID;

    @Test
    @DisplayName("the rows of the document are listed with slot, table, entry and source, and no other row")
    void listsOwnRows() {
        final TranslationTable table = AsideRows.owned(Fixtures.stateful(), Fixtures.FIRE_ID, false);
        final FoundDocumentTexts found = read(table, OWNER, List.of());
        assertThat(found.document()).isEqualTo(OWNER);
        assertThat(found.texts()).singleElement().satisfies(row -> {
            assertThat(row.slot()).isEqualTo("name");
            assertThat(row.entry()).isEqualTo(Fixtures.FIRE_ID);
            assertThat(row.table()).isEqualTo(TranslationToolsTest.document(table).id());
            assertThat(row.sourceLanguage()).isEqualTo(table.sourceLocale());
            assertThat(row.trashed()).isFalse();
            assertThat(row.translations()).extracting(FoundStrings.Text::language)
                    .doesNotContain(table.sourceLocale())
                    .containsExactlyInAnyOrderElementsOf(table.locales().stream()
                            .filter(language -> !language.equals(table.sourceLocale())).toList());
        });
        assertThat(read(table, "character-of-someone-else", List.of()).texts()).isEmpty();
        assertThat(read(Fixtures.stateful(), OWNER, List.of()).texts()).as("a table without owned rows").isEmpty();
    }

    @Test
    @DisplayName("a row of a trashed owner is listed and marked")
    void marksTrashed() {
        final TranslationTable table = AsideRows.aside(Fixtures.stateful(), Fixtures.FIRE_ID);
        assertThat(read(table, OWNER, List.of()).texts()).singleElement()
                .satisfies(row -> assertThat(row.trashed()).isTrue());
    }

    @Test
    @DisplayName("only the asked languages are returned besides the source")
    void filtersLanguages() {
        final TranslationTable table = AsideRows.owned(Fixtures.stateful(), Fixtures.FIRE_ID, false);
        final String wanted = table.locales().stream().filter(language -> !language.equals(table.sourceLocale()))
                .findFirst().orElseThrow();
        assertThat(read(table, OWNER, List.of(wanted)).texts().getFirst().translations())
                .extracting(FoundStrings.Text::language).containsExactly(wanted);
    }

    /**
     * Calls the tool on one table.
     *
     * @param table     the table
     * @param document  the document whose rows to read
     * @param languages the languages to return
     * @return the answer
     */
    @NotNull
    private static FoundDocumentTexts read(@NotNull final TranslationTable table,
                                           @NotNull final String document,
                                           @NotNull final List<String> languages) {
        return TESTER.tool(TranslationAgents.DOCUMENT_TEXTS_READ).documents(TranslationToolsTest.document(table))
                .call(new FindDocumentTexts(document, languages)).requireOutput();
    }
}
