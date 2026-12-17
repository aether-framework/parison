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

package de.splatgames.parison.module.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the translated names and descriptions of modules, document types and formats.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LocalizedDeclarationTest {

    /**
     * The id of the modules declared in the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.notes");

    /**
     * The document type of the test modules.
     */
    private static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * A format with a description and translations.
     */
    private static final TestFormat CSV = new TestFormat("csv", "CSV", Map.of("de", "CSV (eine Tabelle)"),
            Optional.of("One file for spreadsheets"), Map.of("de", "Eine Datei für Tabellen"));

    @Test
    @DisplayName("a module without translations or descriptions declares exactly what it did before")
    void unchangedWithoutTexts() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module);
        });

        assertThat(definition.localizedDisplayName()).isEqualTo(LocalizedText.of("Notes"));
        assertThat(definition.localizedDescription()).isEmpty();
        final DocumentDefinition<Notes> notes = definition.document(NOTES).orElseThrow();
        assertThat(notes.displayName()).isEmpty();
        assertThat(notes.description()).isEmpty();
        final ModuleManifest manifest = ModuleManifest.of(definition, Entry.class);
        assertThat(manifest.toJson()).doesNotContain("displayNameTranslations", "description", "formatDetails");
        assertThat(ModuleManifest.parse(manifest.toJson())).isEqualTo(manifest);
    }

    @Test
    @DisplayName("collects names, descriptions and translations of module, document type and format")
    void collectsTexts() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.displayName("de", "Notizen").displayName("ja", "ノート")
                    .description("Notes for the team").description("de", "Notizen für das Team");
            notes(module).displayName("Note list").displayName("de", "Notizliste")
                    .description("Every note of a project").format(CSV);
        });

        assertThat(definition.displayName()).isEqualTo("Notes");
        assertThat(definition.localizedDisplayName().in("ja-JP")).isEqualTo("ノート");
        assertThat(definition.localizedDescription()).contains(LocalizedText.of("Notes for the team",
                Map.of("de", "Notizen für das Team")));
        final DocumentDefinition<Notes> notes = definition.document(NOTES).orElseThrow();
        assertThat(notes.displayName()).contains(LocalizedText.of("Note list", Map.of("de", "Notizliste")));
        assertThat(notes.description()).contains(LocalizedText.of("Every note of a project"));
    }

    @Test
    @DisplayName("the manifest carries the texts, writes them as JSON and reads them back")
    void manifestCarriesTexts() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.displayName("de", "Notizen").description("Notes for the team");
            notes(module).displayName("Note list").displayName("de", "Notizliste").format(CSV);
        });

        final ModuleManifest manifest = ModuleManifest.of(definition, Entry.class);

        assertThat(manifest.displayNameTranslations()).contains(Map.of("de", "Notizen"));
        assertThat(manifest.description()).contains(LocalizedText.of("Notes for the team"));
        final ModuleManifest.Document document = manifest.documents().getFirst();
        assertThat(document.displayName()).contains(LocalizedText.of("Note list", Map.of("de", "Notizliste")));
        assertThat(document.formatDetails().orElseThrow()).containsExactly(new ModuleManifest.Format("csv",
                LocalizedText.of("CSV", Map.of("de", "CSV (eine Tabelle)")),
                Optional.of(LocalizedText.of("One file for spreadsheets", Map.of("de", "Eine Datei für Tabellen")))));
        assertThat(ModuleManifest.parse(manifest.toJson())).isEqualTo(manifest);
    }

    @Test
    @DisplayName("a manifest written before texts existed reads as one without")
    void oldManifestReads() {
        final ModuleManifest old = ModuleManifest.parse("""
                {
                  "formatVersion" : 1,
                  "id" : "acme.notes",
                  "version" : "1.0.0",
                  "displayName" : "Notes",
                  "requiresHost" : "^0.1",
                  "dependencies" : [ ],
                  "documents" : [ { "name" : "notes", "dataVersion" : 1, "formats" : [ "csv" ] } ],
                  "entryPoint" : "com.acme.NotesModule"
                }
                """);

        assertThat(old.displayNameTranslations()).isEmpty();
        assertThat(old.description()).isEmpty();
        assertThat(old.documents().getFirst().formatDetails()).isEmpty();
        assertThat(old.documents().getFirst().displayName()).isEmpty();
    }

    @Test
    @DisplayName("reports every problem of the texts together")
    void reportsProblems() {
        final List<String> problems = problems(module -> {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
            module.displayName("de", "A").displayName("DE", "B").displayName("not a tag", "C")
                    .displayName("ja", "Line\nbreak");
            module.description("one").description("two").description("fr", " ");
            notes(module).displayName("fr", "Notes").description("x".repeat(201))
                    .format(new TestFormat("bad", "x".repeat(65), Map.of("not a tag", "x"),
                            Optional.of("two\nlines"), Map.of()));
        });

        assertThat(problems).containsExactly(
                "The display name is translated more than once for the language DE; declare each language once",
                "The tag \"not a tag\" of the display name is not a well-formed BCP 47 language tag; use a tag such "
                        + "as de, ja or pt-BR",
                "The display name for \"ja\" contains a line break",
                "The description is declared 2 times; declare it once",
                "The description for \"fr\" is blank",
                "There are translations of the display name of document type acme.notes:notes but no default text to "
                        + "translate; declare the text without a language tag as well",
                "The description of document type acme.notes:notes is 201 characters long, the maximum is 200",
                "The display name of format bad of document type acme.notes:notes is 65 characters long, the maximum "
                        + "is 64",
                "The tag \"not a tag\" of the display name of format bad of document type acme.notes:notes is not a "
                        + "well-formed BCP 47 language tag; use a tag such as de, ja or pt-BR",
                "The description of format bad of document type acme.notes:notes contains a line break");
    }

    @Test
    @DisplayName("a translation without a default text is a problem")
    void translationNeedsDefault() {
        final List<String> problems = problems(module -> {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
            module.description("de", "Notizen");
        });

        assertThat(problems).containsExactly("There are translations of the description but no default text to "
                + "translate; declare the text without a language tag as well");
    }

    @Test
    @DisplayName("the specification rejects null arguments and calls after define")
    void rejectsMisuse() {
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.displayName(null, "x")))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.description("de", null)))
                .isInstanceOf(NullPointerException.class);
        final AtomicReference<ModuleSpec> kept = new AtomicReference<>();
        ModuleDefinition.of(module -> {
            identity(module);
            kept.set(module);
        });
        assertThatThrownBy(() -> kept.get().description("kept")).isInstanceOf(IllegalStateException.class);
    }

    /**
     * Declares the identity every test module shares.
     *
     * @param module the specification
     */
    private static void identity(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
    }

    /**
     * Declares the notes document type.
     *
     * @param module the specification
     * @return the specification of the type
     */
    @NotNull
    private static DocumentSpec<Notes> notes(@NotNull final ModuleSpec module) {
        return module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                .initial(Notes::empty);
    }

    /**
     * Returns the problems of a declaration that must fail.
     *
     * @param declaration the declaration
     * @return the problems
     */
    @NotNull
    private static List<String> problems(@NotNull final Consumer<ModuleSpec> declaration) {
        try {
            ModuleDefinition.of(declaration::accept);
        } catch (final ModuleDefinitionException exception) {
            return exception.problems();
        }
        throw new AssertionError("The declaration was expected to fail");
    }

    /**
     * A module class to name in the manifest.
     */
    private static final class Entry implements ParisonModule {

        /**
         * Creates the module.
         */
        Entry() {
        }

        /**
         * Declares the identity.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            identity(module);
        }
    }

    /**
     * A format whose texts a test chooses.
     *
     * @param name                    the format name
     * @param displayName             the display name
     * @param displayNameTranslations the translations of the display name
     * @param description             the description
     * @param descriptionTranslations the translations of the description
     */
    private record TestFormat(@NotNull String name,
                              @NotNull String displayName,
                              @NotNull Map<String, String> displayNameTranslations,
                              @NotNull Optional<String> description,
                              @NotNull Map<String, String> descriptionTranslations)
            implements DocumentFormat<Notes> {

        /**
         * Writes nothing.
         *
         * @param content the notes
         * @return no files
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Notes content) {
            return FileSet.empty();
        }
    }
}
