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
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.version.VersionRange;
import de.splatgames.parison.module.api.work.ProgressFacet;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the checks {@link ModuleDefinition#of(ParisonModule)} applies to a module declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleDefinitionTest {

    /**
     * The id of the modules declared in the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.notes");

    /**
     * A document type of the test module.
     */
    private static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    @Test
    @DisplayName("builds the definition of a correct declaration with a derived codec")
    void buildsCorrectDeclaration() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.dependsOn(ModuleId.of("core.translation"), "^1.0");
            module.document(NOTES).data(new DataVersion(2), TestBootstraps.schemas(NOTES.typeReference(), 1, 2))
                    .initial(Notes::empty);
        });

        assertThat(definition.id()).isEqualTo(ID);
        assertThat(definition.version()).hasToString("1.0.0");
        assertThat(definition.requiresHost()).hasToString("^0.1");
        assertThat(definition.displayName()).isEqualTo("Notes");
        assertThat(definition.dependencies()).containsExactly(new ModuleDependency(ModuleId.of("core.translation"),
                VersionRange.parse("^1.0")));
        final DocumentDefinition<Notes> notes = definition.document(NOTES).orElseThrow();
        assertThat(notes.currentVersion()).isEqualTo(new DataVersion(2));
        assertThat(notes.newContent()).isEqualTo(Notes.empty());
        assertThat(notes.codec().encodeStart(JsonNodeOps.INSTANCE,
                new Notes(List.of("a"))).result()).hasValueSatisfying(
                        node -> assertThat(node).hasToString("{\"lines\":[\"a\"]}"));
        assertThat(definition.document(DocumentType.of(ID, "other", Notes.class))).isEmpty();
        assertThat(definition).hasToString("ModuleDefinition[acme.notes 1.0.0]");
    }

    @Test
    @DisplayName("lists every missing declaration at once")
    void listsEveryMissingDeclaration() {
        assertThatThrownBy(() -> ModuleDefinition.of(module -> { }))
                .isInstanceOfSatisfying(ModuleDefinitionException.class, exception -> assertThat(
                        exception.problems()).containsExactly(
                                "Missing the module id; declare it with module.id(ModuleId.of(\"acme.example\"))",
                                "Missing the module version; declare it with module.version(\"1.0.0\")",
                                "Missing the host API range; declare it with module.requiresHost(\"^0.1\")",
                                "Missing the display name; declare it with module.displayName(\"Example\")"))
                .hasMessageStartingWith("The declaration of module ")
                .hasMessageContaining(" has 4 problems:\n  - Missing the module id;");
    }

    @Test
    @DisplayName("reports repeated, malformed and contradictory module declarations")
    void reportsModuleProblems() {
        final List<String> problems = problems(module -> {
            module.id(ID).id(ID)
                    .version("1.0")
                    .requiresHost("^x")
                    .displayName("Line\nbreak");
            module.dependsOn(ID, "^1.0");
            module.dependsOn(ModuleId.of("core.a"), "^1.0");
            module.dependsOn(ModuleId.of("core.a"), "^2.0");
            module.dependsOn(ModuleId.of("core.b"), "1.x");
        });

        assertThat(problems).containsExactly(
                "The module id is declared 2 times; declare it once",
                "Invalid version \"1.0\": expected MAJOR.MINOR.PATCH, for example 1.0.0",
                "Invalid version range \"^x\": comparator \"^x\": Invalid version \"x.0.0\": \"x\" is not a number",
                "The display name contains a line break",
                "The dependency on core.a is declared more than once; declare it once, with dependsOn if the "
                        + "module needs it or optionalDependency if it can do without",
                "Invalid version range \"1.x\": comparator \"1.x\": Invalid version \"1.x\": expected "
                        + "MAJOR.MINOR.PATCH, for example 1.0.0");
    }

    @Test
    @DisplayName("reports a self-dependency once the module id is known")
    void reportsSelfDependency() {
        assertThat(problems(module -> {
            identity(module);
            module.dependsOn(ID, "^1.0");
        })).containsExactly("The module depends on itself; remove dependsOn(acme.notes, ...)");
    }

    @Test
    @DisplayName("keeps the reason of a dependency with its translations, and none where nothing was said")
    void keepsDependencyReasons() {
        final ModuleId world = ModuleId.of("core.world");
        final ModuleId maps = ModuleId.of("core.map");
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.dependsOn(world, "^0.1")
                    .dependencyReason(world, "for its calendar and clock")
                    .dependencyReason(world, "de", "für Kalender und Uhr");
            module.optionalDependency(maps, "^0.4");
        });

        assertThat(definition.dependencyReason(world)).hasValueSatisfying(reason -> {
            assertThat(reason.text()).isEqualTo("for its calendar and clock");
            assertThat(reason.translations()).containsExactly(java.util.Map.entry("de", "für Kalender und Uhr"));
        });
        assertThat(definition.dependencyReason(maps)).isEmpty();
        assertThat(definition.dependencyReason(ModuleId.of("core.other"))).isEmpty();
        assertThatThrownBy(() -> definition.dependencyReason(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("reports a reason for a module that is no dependency, a blank one and a translation alone")
    void reportsDependencyReasonProblems() {
        assertThat(problems(module -> {
            identity(module);
            module.dependsOn(ModuleId.of("core.world"), "^0.1");
            module.dependsOn(ModuleId.of("core.map"), "^0.4");
            module.dependencyReason(ModuleId.of("core.other"), "for nothing");
            module.dependencyReason(ModuleId.of("core.world"), " ");
            module.dependencyReason(ModuleId.of("core.map"), "de", "für Karten");
        })).containsExactly(
                "A reason is declared for core.other, which is no dependency of the module; declare "
                        + "module.dependsOn(core.other, ...) or remove the reason",
                "The reason for core.world is blank",
                "Missing the reason for core.map; declare it with module.dependencyReason(core.map, "
                        + "\"what the module uses it for\")",
                "There are translations of the reason for core.map but no default text to translate; declare the "
                        + "text without a language tag as well");
    }

    @Test
    @DisplayName("refuses null arguments of the dependency reason")
    void refusesNullDependencyReasonArguments() {
        final ModuleId world = ModuleId.of("core.world");
        ModuleDefinition.of(module -> {
            identity(module);
            module.dependsOn(world, "^0.1");
            assertThatThrownBy(() -> module.dependencyReason(null, "x")).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> module.dependencyReason(world, null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> module.dependencyReason(world, null, "x"))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> module.dependencyReason(world, "de", null))
                    .isInstanceOf(NullPointerException.class);
        });
    }

    @Test
    @DisplayName("reports blank and overlong display names")
    void reportsDisplayNameProblems() {
        assertThat(problems(module -> module.id(ID).version("1.0.0").requiresHost("^0.1").displayName(" ")))
                .containsExactly("The display name is blank");
        assertThat(problems(module -> module.id(ID).version("1.0.0").requiresHost("^0.1")
                .displayName("x".repeat(65))))
                .containsExactly("The display name is 65 characters long, the maximum is 64");
    }

    @Test
    @DisplayName("keeps a declared icon and has none when the module declares none")
    void keepsIcon() {
        assertThat(ModuleDefinition.of(withIcon("message-square")).icon()).contains("message-square");
        assertThat(ModuleDefinition.of(withIcon("a".repeat(48))).icon()).contains("a".repeat(48));
        assertThat(ModuleDefinition.of(withIcon("grid-2x2")).icon()).contains("grid-2x2");
        assertThat(ModuleDefinition.of(ModuleDefinitionTest::identity).icon()).isEmpty();
    }

    @Test
    @DisplayName("reports repeated, overlong and malformed icons")
    void reportsIconProblems() {
        assertThat(problems(module -> {
            identity(module);
            module.icon("map").icon("map");
        })).containsExactly("The icon is declared 2 times; declare it once");
        assertThat(problems(withIcon("a".repeat(49))))
                .containsExactly("The icon name is 49 characters long, the maximum is 48");
        for (final String malformed : List.of("", "Languages", "message_square", "-map", "map-", "message--square",
                "scroll text", "map\n", "k\u00e4rtchen")) {
            assertThat(problems(withIcon(malformed))).as(malformed).containsExactly("The icon \"" + malformed
                    + "\" is not an icon name; use the name of a Lucide icon in lower-case letters and digits with "
                    + "single hyphens between words, for example module.icon(\"message-square\")");
        }
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.icon(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("name");
    }

    @Test
    @DisplayName("keeps a document type's own icon apart from the module's, and reports a malformed or repeated one")
    void keepsDocumentIcon() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.icon("map");
            module.document(NOTES).data(new DataVersion(2), TestBootstraps.schemas(NOTES.typeReference(), 1, 2))
                    .initial(Notes::empty).icon("grid-3x3");
        });
        assertThat(definition.documentIcon(NOTES.name())).contains("grid-3x3");
        assertThat(definition.documentIcon("other")).isEmpty();
        assertThat(definition.icon()).contains("map");
        assertThat(problems(module -> {
            identity(module);
            module.document(NOTES).data(new DataVersion(2), TestBootstraps.schemas(NOTES.typeReference(), 1, 2))
                    .initial(Notes::empty).icon("Grid");
        })).containsExactly("The icon \"Grid\" of document type " + NOTES.id() + " is not an icon name; use the name "
                + "of a Lucide icon of at most 48 lower-case letters and digits with single hyphens between words, "
                + "for example document.icon(\"grid-3x3\")");
        assertThat(problems(module -> {
            identity(module);
            module.document(NOTES).data(new DataVersion(2), TestBootstraps.schemas(NOTES.typeReference(), 1, 2))
                    .initial(Notes::empty).icon("map").icon("map");
        })).containsExactly("The icon of document type " + NOTES.id() + " is declared 2 times; declare it once");
    }

    @Test
    @DisplayName("tells valid icon names from malformed ones")
    void validatesIconNames() {
        assertThat(ModuleDefinition.isValidIcon("languages")).isTrue();
        assertThat(ModuleDefinition.isValidIcon("arrow-down-0-1")).isTrue();
        assertThat(ModuleDefinition.isValidIcon("3d")).isTrue();
        assertThat(ModuleDefinition.isValidIcon("x")).isTrue();
        assertThat(ModuleDefinition.isValidIcon("a".repeat(48))).isTrue();
        assertThat(ModuleDefinition.isValidIcon("a".repeat(49))).isFalse();
        assertThat(ModuleDefinition.isValidIcon("")).isFalse();
        assertThat(ModuleDefinition.isValidIcon("-")).isFalse();
        assertThat(ModuleDefinition.isValidIcon("a--b")).isFalse();
        assertThat(ModuleDefinition.isValidIcon("A")).isFalse();
        assertThatThrownBy(() -> ModuleDefinition.isValidIcon(null))
                .isInstanceOf(NullPointerException.class).hasMessage("name");
    }

    @Test
    @DisplayName("reports document types of other modules, repeated ones and missing parts")
    void reportsDocumentProblems() {
        final DocumentType<Notes> foreign = DocumentType.of(ModuleId.of("acme.other"), "foreign", Notes.class);
        final DocumentType<String> text = DocumentType.of(ID, "text", String.class);

        final List<String> problems = problems(module -> {
            identity(module);
            module.document(foreign).data(new DataVersion(1), TestBootstraps.schemas(foreign.typeReference(), 1))
                    .initial(Notes::empty);
            module.document(NOTES).initial(Notes::empty).initial(Notes::empty);
            final DocumentSpec<Notes> _ = module.document(NOTES);
            module.document(text).data(new DataVersion(1), TestBootstraps.schemas(text.typeReference(), 1))
                    .data(new DataVersion(1), TestBootstraps.schemas(text.typeReference(), 1));
        });

        assertThat(problems).containsExactly(
                "Document type acme.other:foreign belongs to module acme.other, not to acme.notes; create it with "
                        + "DocumentType.of(acme.notes, ...)",
                "Document type acme.notes:notes declares no data version; declare it with .data(new DataVersion(1), "
                        + "bootstrap), the bootstrap registering a schema for version 1",
                "Document type acme.notes:notes declares its initial content 2 times; declare it once",
                "Document type acme.notes:notes is declared more than once",
                "Document type acme.notes:text declares no codec, and its value type java.lang.String is not a "
                        + "public record a codec could be derived from; declare one with .codec(...)",
                "Document type acme.notes:text declares its data 2 times; declare it once",
                "Document type acme.notes:text declares no initial content; declare it with .initial(...)");
    }

    @Test
    @DisplayName("accepts a declared codec for a type that is not a record and rejects a second one")
    void acceptsDeclaredCodec() {
        final DocumentType<String> text = DocumentType.of(ID, "text", String.class);

        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.document(text).codec(Codecs.STRING)
                    .data(new DataVersion(1), TestBootstraps.schemas(text.typeReference(), 1))
                    .initial(() -> "");
        });

        assertThat(definition.document(text).orElseThrow().codec()).isSameAs(Codecs.STRING);
        assertThat(problems(module -> {
            identity(module);
            module.document(text).codec(Codecs.STRING).codec(Codecs.STRING)
                    .data(new DataVersion(1), TestBootstraps.schemas(text.typeReference(), 1))
                    .initial(() -> "");
        })).containsExactly("Document type acme.notes:text declares 2 codecs; declare one");
    }

    @Test
    @DisplayName("checks the bootstrap against the declared current data version")
    void checksBootstrapAgainstCurrentVersion() {
        final TypeReference reference = NOTES.typeReference();

        assertThat(problems(withData(0, TestBootstraps.schemas(reference, 1))))
                .containsExactly("Document type acme.notes:notes declares data version 0; data versions start at 1");
        assertThat(problems(withData(2, TestBootstraps.schemas(reference, 1))))
                .containsExactly("The bootstrap of document type acme.notes:notes registers no schema for its "
                        + "current data version 2; registered are [1]");
        assertThat(problems(withData(1, TestBootstraps.schemas(reference, 1, 2)))).containsExactly(
                "The bootstrap of document type acme.notes:notes registers a schema for version 2, above the "
                        + "current data version 1",
                "The fix v2 of document type acme.notes:notes leads to version 2, above the current data version 1");
        assertThat(problems(withData(2, TestBootstraps.schemas(new TypeReference("acme.notes:other"), 1, 2))))
                .containsExactly("The fix v2 of document type acme.notes:notes is registered under "
                        + "acme.notes:other; register it under the document type's typeReference()");
        assertThat(problems(withData(1, TestBootstraps.failing()))).containsExactly(
                "The bootstrap of document type acme.notes:notes failed: java.lang.IllegalStateException: broken");
    }

    @Test
    @DisplayName("keeps valid formats in order and reports invalid, repeated and unnamed ones")
    void checksFormats() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module).format(new NamedFormat("csv", "CSV")).format(new NamedFormat("yaml", "YAML"));
        });

        assertThat(definition.document(NOTES).orElseThrow().formats()).map(DocumentFormat::name)
                .containsExactly("csv", "yaml");
        assertThat(definition.document(NOTES).orElseThrow().format("yaml")).isPresent();
        assertThat(definition.document(NOTES).orElseThrow().format("json")).isEmpty();
        assertThat(problems(module -> {
            identity(module);
            notes(module).format(new NamedFormat("CSV", "CSV")).format(new NamedFormat("csv", "CSV"))
                    .format(new NamedFormat("csv", "Again")).format(new NamedFormat("yaml", " "));
        })).containsExactly(
                "Format \"CSV\" of document type acme.notes:notes has an invalid name; use lower-case letters a-z, "
                        + "digits and single inner hyphens, starting with a letter",
                "Document type acme.notes:notes declares the format csv more than once",
                "Format yaml of document type acme.notes:notes has a blank display name");
    }

    @Test
    @DisplayName("rejects use of the specification after define has returned")
    void rejectsKeptSpecification() {
        final AtomicReference<ModuleSpec> kept = new AtomicReference<>();
        ModuleDefinition.of(module -> {
            identity(module);
            kept.set(module);
        });

        assertThatThrownBy(() -> kept.get().displayName("Later"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The module specification is only valid during define(ModuleSpec); do not keep it");
    }

    @Test
    @DisplayName("fails when the initial content supplier returns null")
    void rejectsNullInitialContent() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(() -> null);
        });

        assertThatThrownBy(() -> definition.document(NOTES).orElseThrow().newContent())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The initial content of acme.notes:notes is null");
    }

    @Test
    @DisplayName("a document type without a progress function reports no progress")
    void reportsNoProgressWithoutFunction() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module);
        });
        final DocumentDefinition<Notes> notes = definition.document(NOTES).orElseThrow();

        assertThat(notes.reportsProgress()).isFalse();
        assertThat(notes.progressOf(new Notes(List.of("a")))).isEmpty();
    }

    @Test
    @DisplayName("progressOf returns the declared facets in order")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void returnsDeclaredProgress() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module).progress(notes -> List.of(ProgressFacet.of("lines", notes.lines().size(), 10),
                    ProgressFacet.language("de", 0, 0)));
        });
        final DocumentDefinition<Notes> notes = definition.document(NOTES).orElseThrow();

        assertThat(notes.reportsProgress()).isTrue();
        assertThat(notes.progressOf(new Notes(List.of("a", "b")))).containsExactly(
                new ProgressFacet(ProgressFacet.Kind.PLAIN, "lines", 2, 10),
                new ProgressFacet(ProgressFacet.Kind.LANGUAGE, "de", 0, 0));
        assertThatThrownBy(() -> notes.progressOf(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("content");
    }

    @Test
    @DisplayName("progressOf rejects null results, null facets and repeated facets")
    void checksProgressResults() {
        assertThatThrownBy(() -> withProgress(notes -> null).progressOf(Notes.empty()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The progress function of acme.notes:notes returned null; return an empty list to report "
                        + "nothing");
        assertThatThrownBy(() -> withProgress(notes -> Arrays.asList(ProgressFacet.of("a", 0, 1), null))
                .progressOf(Notes.empty()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The progress function of acme.notes:notes returned a list containing null");
        assertThatThrownBy(() -> withProgress(notes -> List.of(ProgressFacet.language("ja", 0, 1),
                ProgressFacet.language("ja", 1, 1))).progressOf(Notes.empty()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The progress function of acme.notes:notes returned the LANGUAGE facet ja more than once");
        assertThat(withProgress(notes -> List.of(ProgressFacet.language("ja", 0, 1), ProgressFacet.of("ja", 1, 1)))
                .progressOf(Notes.empty())).as("the same id in two kinds").hasSize(2);
    }

    @Test
    @DisplayName("reports a progress function declared twice")
    void reportsRepeatedProgress() {
        assertThat(problems(module -> {
            identity(module);
            notes(module).progress(notes -> List.of()).progress(notes -> List.of());
        })).containsExactly("Document type acme.notes:notes declares its progress 2 times; declare it once");
    }

    @Test
    @DisplayName("rejects null arguments right away")
    void rejectsNull() {
        assertThatThrownBy(() -> ModuleDefinition.of(null)).hasMessage("module");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.id(null))).hasMessage("id");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.document(NOTES).codec(null)))
                .hasMessage("codec");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.document(NOTES).progress(null)))
                .hasMessage("progress");
    }

    /**
     * Returns the notes type declared with a progress function.
     *
     * @param fn the progress function
     * @return the checked definition of the notes type
     */
    @NotNull
    private static DocumentDefinition<Notes> withProgress(@NotNull final Function<Notes, List<ProgressFacet>> fn) {
        return ModuleDefinition.of(module -> {
            identity(module);
            notes(module).progress(fn);
        }).document(NOTES).orElseThrow();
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
     * Returns a module with a valid identity and the given icon.
     *
     * @param icon the icon name
     * @return the module
     */
    @NotNull
    private static ParisonModule withIcon(@NotNull final String icon) {
        return module -> {
            identity(module);
            module.icon(icon);
        };
    }

    /**
     * Declares the notes type with valid data and initial content.
     *
     * @param module the specification
     * @return the specification of the notes type, to add formats
     */
    @NotNull
    private static DocumentSpec<Notes> notes(@NotNull final ModuleSpec module) {
        return module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                .initial(Notes::empty);
    }

    /**
     * A format that only has a name, enough to test the declaration checks.
     *
     * @param name        the format name
     * @param displayName the display name
     */
    private record NamedFormat(@NotNull String name, @NotNull String displayName) implements DocumentFormat<Notes> {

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

    /**
     * Returns a module that declares its identity and the notes type with the given data.
     *
     * @param version   the current data version
     * @param bootstrap the bootstrap
     * @return the module
     */
    @NotNull
    private static ParisonModule withData(final int version,
                                          @NotNull final DataFixerBootstrap bootstrap) {
        return module -> {
            identity(module);
            module.document(NOTES).data(new DataVersion(version), bootstrap).initial(Notes::empty);
        };
    }

    /**
     * Returns the problems a declaration reports.
     *
     * @param module the module
     * @return the problems
     * @throws AssertionError if the declaration has no problems
     */
    @NotNull
    private static List<String> problems(@NotNull final ParisonModule module) {
        try {
            ModuleDefinition.of(module);
        } catch (final ModuleDefinitionException exception) {
            return exception.problems();
        }
        throw new AssertionError("The declaration has no problems");
    }
}
