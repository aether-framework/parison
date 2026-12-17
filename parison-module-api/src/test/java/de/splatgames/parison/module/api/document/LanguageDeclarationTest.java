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

package de.splatgames.parison.module.api.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link ProjectLanguages} and the declaration of document languages: the checks of {@link ModuleDefinition},
 * and those of {@link DocumentDefinition#languagesOf(Object)} and
 * {@link DocumentDefinition#adoptLanguages(Object, ProjectLanguages)}. The document is a recording sheet whose lines
 * are the languages it is voiced in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class LanguageDeclarationTest {

    /**
     * The id of the modules declared in the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.voice");

    /**
     * The recording sheet document type: each line is a language the sheet is recorded in.
     */
    private static final DocumentType<Notes> SHEET = DocumentType.of(ID, "sheet", Notes.class);

    /**
     * The project of the tests: English source, German and Japanese.
     */
    private static final ProjectLanguages PROJECT = ProjectLanguages.of("en", "de", "ja");

    @Test
    @DisplayName("project languages keep their order, compare without case and know what a document lacks")
    void projectLanguages() {
        assertThat(PROJECT.source()).contains("en");
        assertThat(PROJECT.languages()).containsExactly("en", "de", "ja");
        assertThat(PROJECT.contains("JA")).isTrue();
        assertThat(PROJECT.missingFrom(List.of("EN", "fr"))).containsExactly("de", "ja");
        assertThat(PROJECT.extraIn(List.of("EN", "fr", "FR"))).containsExactly("fr");
        assertThat(ProjectLanguages.none().isEmpty()).isTrue();
        assertThat(ProjectLanguages.none().source()).isEmpty();
    }

    @Test
    @DisplayName("project languages refuse a malformed tag, a duplicate, a foreign source and too many languages")
    void projectLanguagesRefuse() {
        assertThatThrownBy(() -> ProjectLanguages.of("en", "not a tag"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a tag");
        assertThatThrownBy(() -> ProjectLanguages.of("pt-BR", "pt-br"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("more than once");
        assertThatThrownBy(() -> new ProjectLanguages(Optional.of("fr"), List.of("en")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("source language fr");
        final List<String> many = new ArrayList<>();
        for (int index = 0; index <= ProjectLanguages.MAX_LANGUAGES; index++) {
            many.add("en-x-" + index);
        }
        assertThatThrownBy(() -> new ProjectLanguages(Optional.empty(), many))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maximum");
    }

    @Test
    @DisplayName("a type without languages works in none and adopts nothing")
    void absentIsQuiet() {
        final DocumentDefinition<Notes> sheet = define(null, null);
        final Notes notes = new Notes(List.of("en"));

        assertThat(sheet.worksInLanguages()).isFalse();
        assertThat(sheet.languagesOf(notes)).isEmpty();
        assertThat(sheet.adoptLanguages(notes, PROJECT)).isSameAs(notes);
    }

    @Test
    @DisplayName("a type with languages reads them once each and adds the project's missing ones")
    void adopts() {
        final DocumentDefinition<Notes> sheet = define(Notes::lines, LanguageDeclarationTest::addMissing);

        assertThat(sheet.worksInLanguages()).isTrue();
        assertThat(sheet.languagesOf(new Notes(List.of("fr", "FR", "en")))).containsExactly("fr", "en");
        assertThat(sheet.adoptLanguages(new Notes(List.of("fr")), PROJECT).lines())
                .containsExactly("fr", "en", "de", "ja");
    }

    @Test
    @DisplayName("languages are declared at most once")
    void declaredOnce() {
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).languages(Notes::lines, LanguageDeclarationTest::addMissing)
                    .languages(Notes::lines, LanguageDeclarationTest::addMissing);
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("declares its languages 2 times");
    }

    @Test
    @DisplayName("the checks name the document type when the module breaks the contract")
    void contractIsChecked() {
        final Notes notes = new Notes(List.of("fr"));
        assertThatThrownBy(() -> define(content -> null, LanguageDeclarationTest::addMissing).languagesOf(notes))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("acme.voice:sheet returned null");
        assertThatThrownBy(() -> define(content -> Arrays.asList("en", null), LanguageDeclarationTest::addMissing)
                .languagesOf(notes)).isInstanceOf(IllegalStateException.class).hasMessageContaining("null");
        assertThatThrownBy(() -> define(content -> List.of("no tag"), LanguageDeclarationTest::addMissing)
                .languagesOf(notes)).isInstanceOf(IllegalStateException.class).hasMessageContaining("no tag");
        assertThatThrownBy(() -> define(Notes::lines, (content, project) -> null).adoptLanguages(notes, PROJECT))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("returned null");
        assertThatThrownBy(() -> define(Notes::lines, (content, project) -> content).adoptLanguages(notes, PROJECT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("did not add the project's language en");
        assertThatThrownBy(() -> define(Notes::lines, (content, project) -> new Notes(project.languages()))
                .adoptLanguages(notes, PROJECT))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("removed the language fr");
    }

    /**
     * Defines the module and returns its sheet type.
     *
     * @param read  the languages function, or {@code null} to declare none
     * @param adopt the adopt function, used when {@code read} is given
     * @return the checked type
     */
    @NotNull
    private static DocumentDefinition<Notes> define(@Nullable final Function<Notes, List<String>> read,
                                                    @Nullable final BiFunction<Notes, ProjectLanguages, Notes> adopt) {
        return ModuleDefinition.of(module -> {
            identity(module);
            final DocumentSpec<Notes> spec = sheet(module);
            if (read != null) {
                spec.languages(read, adopt);
            }
        }).document(SHEET).orElseThrow();
    }

    /**
     * Adds the project's languages that a sheet lacks.
     *
     * @param notes   the sheet
     * @param project the project's languages
     * @return the sheet with every project language
     */
    @NotNull
    private static Notes addMissing(@NotNull final Notes notes, @NotNull final ProjectLanguages project) {
        final List<String> all = new ArrayList<>(notes.lines());
        all.addAll(project.missingFrom(notes.lines()));
        return new Notes(all);
    }

    @Test
    @DisplayName("initial content from the project's languages gets them, and none when the project has none")
    void initialContentFromLanguages() {
        final DocumentDefinition<Notes> sheet = ModuleDefinition.of(module -> {
            identity(module);
            module.document(SHEET).data(new DataVersion(1), TestBootstraps.schemas(SHEET.typeReference(), 1))
                    .initial(project -> new Notes(project.languages()));
        }).document(SHEET).orElseThrow();

        assertThat(sheet.newContent(PROJECT).lines()).containsExactly("en", "de", "ja");
        assertThat(sheet.newContent(ProjectLanguages.none()).lines()).isEmpty();
        assertThat(sheet.newContent().lines()).isEmpty();
        assertThatThrownBy(() -> sheet.newContent(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("the plain initial content ignores the project's languages")
    void plainInitialContentIgnoresLanguages() {
        final DocumentDefinition<Notes> sheet = ModuleDefinition.of(module -> {
            identity(module);
            sheet(module);
        }).document(SHEET).orElseThrow();

        assertThat(sheet.newContent(PROJECT)).isEqualTo(Notes.empty());
    }

    @Test
    @DisplayName("fails when initial content is declared in both forms, or the function returns null")
    void rejectsTwoInitialsAndNull() {
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).initial(project -> Notes.empty());
        })).hasMessageContaining("declares its initial content 2 times; declare it once");

        final DocumentDefinition<Notes> sheet = ModuleDefinition.of(module -> {
            identity(module);
            module.document(SHEET).data(new DataVersion(1), TestBootstraps.schemas(SHEET.typeReference(), 1))
                    .initial(project -> null);
        }).document(SHEET).orElseThrow();
        assertThatThrownBy(() -> sheet.newContent(PROJECT)).isInstanceOf(IllegalStateException.class)
                .hasMessage("The initial content of acme.voice:sheet is null");
    }

    /**
     * Declares the module's identity.
     *
     * @param module the specification
     */
    private static void identity(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Voice");
    }

    /**
     * Declares the sheet document type.
     *
     * @param module the specification
     * @return the specification of the type
     */
    @NotNull
    private static DocumentSpec<Notes> sheet(@NotNull final ModuleSpec module) {
        return module.document(SHEET).data(new DataVersion(1), TestBootstraps.schemas(SHEET.typeReference(), 1))
                .initial(Notes::empty);
    }
}
