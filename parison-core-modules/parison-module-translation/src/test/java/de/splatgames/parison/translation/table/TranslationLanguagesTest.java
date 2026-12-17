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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.TranslationWork;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how a translation table works in a project's languages: which it reports and how it takes on the project's.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationLanguagesTest {

    @Test
    @DisplayName("reports its locales as its languages, the source included, without one that is no language tag")
    void reportsLanguages() {
        assertThat(Fixtures.table().languages()).containsExactly("en", "de", "ja");
        assertThat(new TranslationTable("en", List.of("en", "en-ab-cd", "pt-BR"), List.of()).languages())
                .containsExactly("en", "pt-BR");
    }

    @Test
    @DisplayName("adds the project's new languages after its own, keeping entries, review and unknown fields")
    void addsLanguages() {
        final TranslationTable table = withUnknownField(Fixtures.stateful());

        final TranslationTable adopted = table.withLanguages(ProjectLanguages.of("en", "de", "fr", "ja", "pt-BR"));

        assertThat(adopted.locales()).containsExactly("en", "de", "ja", "fr", "pt-BR");
        assertThat(adopted.sourceLocale()).isEqualTo("en");
        assertThat(adopted.entries()).isEqualTo(table.entries());
        assertThat(adopted.review()).isTrue();
        assertThat(adopted.unknownFields()).isEqualTo(table.unknownFields());
        assertThat(adopted.state(adopted.entries().getFirst(), "fr")).isEqualTo(TextState.MISSING);
        assertThat(adopted.withLanguages(ProjectLanguages.of("en", "de", "fr", "ja", "pt-BR"))).isSameAs(adopted);
    }

    @Test
    @DisplayName("returns itself when it has every language, compared without regard to case, and never removes one")
    void keepsWhatItHas() {
        final TranslationTable table = new TranslationTable("en", List.of("en", "pt-BR", "ja"), List.of(
                TranslationTable.Entry.create("a", Fixtures.texts("en", "A"), Optional.empty())));

        assertThat(table.withLanguages(ProjectLanguages.of("EN", "pt-br"))).isSameAs(table);
        assertThat(table.withLanguages(ProjectLanguages.of("ja"))).isSameAs(table);
        assertThat(table.withLanguages(ProjectLanguages.none())).isSameAs(table);
        assertThat(table.withLanguages(new ProjectLanguages(Optional.empty(), List.of("en")))).isSameAs(table);
    }

    @Test
    @DisplayName("writes a new language with its first subtag in lower case and the rest as the project does")
    void writesNewLanguagesAsLocales() {
        final TranslationTable adopted = Fixtures.table().withLanguages(new ProjectLanguages(Optional.empty(),
                List.of("FR-ca", "zh-Hant-TW")));

        assertThat(adopted.locales()).containsExactly("en", "de", "ja", "fr-ca", "zh-Hant-TW");
    }

    @Test
    @DisplayName("keeps its source language once a text exists, even when the project's differs")
    void keepsItsSourceOnceWritten() {
        final TranslationTable table = Fixtures.stateful();

        assertThat(table.withLanguages(ProjectLanguages.of("de", "en", "ja"))).isSameAs(table);
        final TranslationTable adopted = table.withLanguages(ProjectLanguages.of("ko", "en"));
        assertThat(adopted.sourceLocale()).isEqualTo("en");
        assertThat(adopted.locales()).containsExactly("en", "de", "ja", "ko");
        assertThat(TranslationWork.of(adopted)).containsAll(TranslationWork.of(table));
    }

    @Test
    @DisplayName("keeps its source language for a text of white space only, which is still a text written")
    void keepsItsSourceForWhiteSpaceTexts() {
        final TranslationTable table = new TranslationTable("en", List.of("en"), List.of(
                TranslationTable.Entry.create("a", Fixtures.texts("en", " "), Optional.empty())));

        final TranslationTable adopted = table.withLanguages(ProjectLanguages.of("de"));

        assertThat(adopted.sourceLocale()).isEqualTo("en");
        assertThat(adopted.locales()).containsExactly("en", "de");
    }

    @Test
    @DisplayName("follows the project's source and order while no entry has a text, as a new table does")
    void followsTheProjectWhileUnwritten() {
        final TranslationTable adopted = TranslationTable.empty().withLanguages(ProjectLanguages.of("de", "ja"));

        assertThat(adopted.sourceLocale()).isEqualTo("de");
        assertThat(adopted.locales()).containsExactly("de", "ja", "en");

        final TranslationTable keys = new TranslationTable("en", List.of("en", "fr"), List.of(
                TranslationTable.Entry.create("menu.start", Map.of(), Optional.of("Main menu button"))));
        final TranslationTable keyed = keys.withLanguages(ProjectLanguages.of("ja", "FR", "en"));
        assertThat(keyed.sourceLocale()).isEqualTo("ja");
        assertThat(keyed.locales()).containsExactly("ja", "fr", "en");
        assertThat(keyed.entries()).isEqualTo(keys.entries());
    }

    @Test
    @DisplayName("an unwritten table changes nothing when it has every language and the project's source")
    void leavesAnUnwrittenTableWithEverything() {
        final TranslationTable table = new TranslationTable("de", List.of("ja", "de", "en"), List.of());

        assertThat(table.withLanguages(ProjectLanguages.of("de", "ja"))).isSameAs(table);
    }

    @Test
    @DisplayName("an unwritten table follows a source it already has, keeping its locales")
    void followsAnExistingSource() {
        final TranslationTable table = new TranslationTable("en", List.of("en", "de"), List.of());

        final TranslationTable adopted = table.withLanguages(ProjectLanguages.of("de", "en"));

        assertThat(adopted.sourceLocale()).isEqualTo("de");
        assertThat(adopted.locales()).containsExactly("de", "en");
    }

    @Test
    @DisplayName("refuses a project language that cannot be a locale, naming it, and a null project")
    void refusesWhatCannotBeALocale() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Fixtures.table().withLanguages(ProjectLanguages.of("en", "en-x-ab")))
                .withMessageContaining("en-x-ab");
        assertThatNullPointerException().isThrownBy(() -> Fixtures.table().withLanguages(null));
    }

    @Test
    @DisplayName("the table type declares its languages, and Parison's checks accept what it adopts")
    void declaresLanguages() {
        final DocumentDefinition<TranslationTable> table = ModuleDefinition.of(new TranslationModule())
                .document(TranslationModule.TABLE).orElseThrow();
        final ProjectLanguages project = ProjectLanguages.of("en", "de", "ja", "ko");

        assertThat(table.worksInLanguages()).isTrue();
        assertThat(table.languagesOf(Fixtures.table())).containsExactly("en", "de", "ja");
        assertThat(table.adoptLanguages(Fixtures.stateful(), project).locales())
                .containsExactly("en", "de", "ja", "ko");
        final TranslationTable created = table.adoptLanguages(table.newContent(), ProjectLanguages.of("ja", "en"));
        assertThat(created.sourceLocale()).isEqualTo("ja");
        assertThat(table.languagesOf(created)).containsExactly("ja", "en");
        assertThat(project.missingFrom(table.languagesOf(table.adoptLanguages(Fixtures.table(), project))))
                .isEmpty();
    }

    @Test
    @DisplayName("a new table starts in exactly the project's languages, and in English when the project has none")
    void startsInTheProjectsLanguages() {
        final DocumentDefinition<TranslationTable> table = ModuleDefinition.of(new TranslationModule())
                .document(TranslationModule.TABLE).orElseThrow();

        final TranslationTable german = table.adoptLanguages(table.newContent(ProjectLanguages.of("de", "ja")),
                ProjectLanguages.of("de", "ja"));
        assertThat(german.locales()).containsExactly("de", "ja");
        assertThat(german.sourceLocale()).isEqualTo("de");
        final TranslationTable ordered = table.newContent(ProjectLanguages.of("ja", "en", "pt-BR"));
        assertThat(ordered.locales()).containsExactly("ja", "en", "pt-BR");
        assertThat(ordered.sourceLocale()).isEqualTo("ja");
        assertThat(table.newContent(ProjectLanguages.none())).isEqualTo(TranslationTable.empty());
        assertThat(TranslationTable.initial(ProjectLanguages.none())).isEqualTo(TranslationTable.empty());
        assertThatNullPointerException().isThrownBy(() -> TranslationTable.initial(null));
    }

    /**
     * Returns a table with an unknown field added.
     *
     * @param table the table
     * @return the same table with a {@code glossary} field
     */
    @NotNull
    private static TranslationTable withUnknownField(@NotNull final TranslationTable table) {
        return new TranslationTable(table.sourceLocale(), table.locales(), table.entries(), table.review(),
                Map.of("glossary", JsonNodeOps.INSTANCE.createString("Mira")));
    }
}
