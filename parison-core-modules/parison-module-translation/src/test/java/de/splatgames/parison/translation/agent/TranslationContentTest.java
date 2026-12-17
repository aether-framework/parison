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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ResourceRun;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.agent.LanguageArguments;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.format.CsvFormat;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks what the Translation module offers agents besides tools: the prompts that ask a model to translate what is
 * left or to proofread a language, and the tables as CSV resources, which forget a table the caller may no longer
 * read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationContentTest {

    /**
     * The module under test.
     */
    @NotNull
    private final ModuleTester tester = ModuleTester.of(TranslationModule.class);

    /**
     * A second table, with French.
     */
    @NotNull
    private final ProjectDocument<TranslationTable> menu = new ProjectDocument<>(TranslationModule.TABLE, "t2", "Menu",
            new TranslationTable("en", List.of("en", "fr"), List.of(), false, Map.of()));

    @Test
    @DisplayName("the module offers two prompts and one resource")
    void declaresContent() {
        final ModuleDefinition definition = this.tester.definition();

        assertThat(definition.prompts()).extracting(prompt -> prompt.ref().id())
                .containsExactly("core.translation.review_untranslated", "core.translation.proofread_language");
        assertThat(definition.resources()).extracting(resource -> resource.ref().id())
                .containsExactly("core.translation.table_csv");
    }

    @Test
    @DisplayName("review_untranslated names the language and what is left in it, and attaches the table")
    void rendersUntranslated() throws ToolFailure {
        final PromptMessages messages = this.tester.prompt(TranslationAgents.REVIEW_UNTRANSLATED)
                .documents(TranslationToolsTest.document(Fixtures.stateful()), this.menu)
                .render(Map.of("language", "ja", "table", TranslationToolsTest.TABLE));

        assertThat(messages.messages().getFirst().role()).isEqualTo(PromptMessage.Role.USER);
        assertThat(messages.messages().getFirst().text()).contains("Japanese (ja)").contains("Dialog")
                .contains("2 strings").contains("strings_read").contains("translations_add");
        assertThat(messages.messages()).extracting(PromptMessage::resource).contains(
                TranslationAgents.TABLE_CSV.uri("test-project", Map.of("table", TranslationToolsTest.TABLE)));
    }

    @Test
    @DisplayName("proofread_language covers every table with the language when none is named, and attaches each")
    void rendersProofreading() throws ToolFailure {
        final PromptMessages messages = this.tester.prompt(TranslationAgents.PROOFREAD_LANGUAGE)
                .documents(TranslationToolsTest.document(Fixtures.stateful()), this.menu)
                .render(new LanguageArguments("de", Optional.empty()));

        assertThat(messages.messages().getFirst().text()).contains("German (de)").contains("translations_change")
                .contains("translations_review");
        assertThat(messages.messages()).extracting(PromptMessage::resource).containsOnlyOnce(
                TranslationAgents.TABLE_CSV.uri("test-project", Map.of("table", TranslationToolsTest.TABLE)));
        assertThat(messages.messages()).extracting(PromptMessage::resource).doesNotContain(
                TranslationAgents.TABLE_CSV.uri("test-project", Map.of("table", "t2")));
    }

    @Test
    @DisplayName("a prompt names an unknown table, and a language no table has")
    void promptsRefuseUnknownPlaces() {
        assertThatThrownBy(() -> this.tester.prompt(TranslationAgents.PROOFREAD_LANGUAGE)
                .documents(TranslationToolsTest.document(Fixtures.stateful()))
                .render(new LanguageArguments("ja", Optional.of("nope"))))
                .isInstanceOf(ToolFailure.class).hasMessageContaining("nope");
        assertThatThrownBy(() -> this.tester.prompt(TranslationAgents.REVIEW_UNTRANSLATED)
                .documents(TranslationToolsTest.document(Fixtures.stateful()))
                .render(new LanguageArguments("ko", Optional.empty())))
                .isInstanceOf(ToolFailure.class).hasMessageContaining("ko");
    }

    @Test
    @DisplayName("the prompts complete languages and tables from what the caller may read")
    void completes() {
        assertThat(this.tester.prompt(TranslationAgents.REVIEW_UNTRANSLATED)
                .documents(TranslationToolsTest.document(Fixtures.stateful()), this.menu).complete("language", ""))
                .containsExactly("de", "ja", "fr");
        assertThat(this.tester.prompt(TranslationAgents.PROOFREAD_LANGUAGE)
                .documents(TranslationToolsTest.document(Fixtures.stateful()), this.menu).complete("table", "t"))
                .containsExactly(TranslationToolsTest.TABLE, "t2");
    }

    @Test
    @DisplayName("each table is a CSV resource as the export writes it, and a hidden table is gone from the list")
    void offersTablesAsCsv() throws ToolFailure {
        final ProjectDocument<TranslationTable> dialog = TranslationToolsTest.document(Fixtures.stateful());
        final ResourceRun run = this.tester.resource(TranslationAgents.TABLE_CSV).documents(dialog, this.menu);

        assertThat(run.list()).containsExactly(
                new ResourceEntry(ResourceUri.module("test-project", TranslationModule.ID, "tables/t1.csv"), "Dialog",
                        null, "text/csv"),
                new ResourceEntry(ResourceUri.module("test-project", TranslationModule.ID, "tables/t2.csv"), "Menu",
                        null, "text/csv"));
        assertThat(run.read(Map.of("table", TranslationToolsTest.TABLE))).isEqualTo(ResourceContent.text(
                new CsvFormat().write(Fixtures.stateful()).text(CsvFormat.FILE), "text/csv"));
        run.assertListedReadable();
        run.assertForgets(dialog);
        assertThatThrownBy(() -> run.read(Map.of("table", "nope"))).isInstanceOf(ToolFailure.class);
    }
}
