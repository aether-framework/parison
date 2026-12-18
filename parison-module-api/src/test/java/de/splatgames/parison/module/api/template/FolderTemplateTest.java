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

package de.splatgames.parison.module.api.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.template.TemplateProblem.Kind;
import de.splatgames.parison.module.api.testing.Patience;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests reading and checking folder templates: the model built, and every problem with its place and words.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FolderTemplateTest {

    /**
     * Reads a template that must have problems.
     *
     * @param yaml the text
     * @return the problems
     */
    @NotNull
    private static List<TemplateProblem> problems(@NotNull final String yaml) {
        final FolderTemplateCheck check = FolderTemplate.read(yaml);
        assertThat(check.ok()).as("expected problems in:\n%s", yaml).isFalse();
        return check.problems();
    }

    /**
     * Reads a template that must have exactly one problem.
     *
     * @param yaml the text
     * @return the problem
     */
    @NotNull
    private static TemplateProblem single(@NotNull final String yaml) {
        final List<TemplateProblem> problems = problems(yaml);
        assertThat(problems).as("problems of:\n%s", yaml).hasSize(1);
        return problems.getFirst();
    }

    @Nested
    @DisplayName("a valid template")
    final class Valid {

        @Test
        @DisplayName("is built with its texts, translations, folders, modules and positions")
        void buildsTheModel() {
            final FolderTemplate template = FolderTemplate.read("""
                    format: 1
                    name: By chapter
                    description: A folder per chapter
                    translations:
                      de:
                        name: Nach Kapiteln
                        description: Ein Ordner pro Kapitel
                      ja:
                        name: 章ごと
                    folders:
                      - name: Chapters
                        translations: { de: Kapitel, ja: 章 }
                        folders:
                          - name: 01 Prologue
                            modules: [core.translation, acme.maps]
                      - name: Shared
                        modules:
                          - core.translation
                    """).require();

            assertThat(template.format()).isEqualTo(1);
            assertThat(template.name().text()).isEqualTo("By chapter");
            assertThat(template.name().translations()).isEqualTo(Map.of("de", "Nach Kapiteln", "ja", "章ごと"));
            assertThat(template.description()).hasValueSatisfying(text -> {
                assertThat(text.text()).isEqualTo("A folder per chapter");
                assertThat(text.translations()).isEqualTo(Map.of("de", "Ein Ordner pro Kapitel"));
            });
            assertThat(template.folders()).hasSize(2);
            final FolderTemplate.Folder chapters = template.folders().getFirst();
            assertThat(chapters.name().in("de")).isEqualTo("Kapitel");
            assertThat(chapters.line()).isEqualTo(11);
            assertThat(chapters.column()).isEqualTo(5);
            assertThat(chapters.folders().getFirst().name().text()).isEqualTo("01 Prologue");
            assertThat(chapters.folders().getFirst().modules()).containsExactly(ModuleId.of("core.translation"),
                    ModuleId.of("acme.maps"));
            assertThat(template.folderCount()).isEqualTo(3);
            assertThat(template.suggestedModules()).containsExactly(ModuleId.of("core.translation"),
                    ModuleId.of("acme.maps"));
            assertThat(template).hasToString("FolderTemplate[By chapter, 3 folders]");
        }

        @Test
        @DisplayName("needs no format, no description and no translations")
        void minimal() {
            final FolderTemplate template = FolderTemplate.read("name: Flat\nfolders:\n  - name: Everything\n")
                    .require();

            assertThat(template.format()).isEqualTo(FolderTemplate.FORMAT);
            assertThat(template.description()).isEmpty();
            assertThat(template.folders()).singleElement().satisfies(folder -> {
                assertThat(folder.folders()).isEmpty();
                assertThat(folder.modules()).isEmpty();
            });
        }

        @Test
        @DisplayName("reads the same from bytes, skips a byte order mark and accepts every line break")
        void bytesBomAndLineBreaks() {
            final String text = "name: Flat\r\nfolders:\r  - name: Everything\n";
            final FolderTemplate fromText = FolderTemplate.read("﻿" + text).require();
            final FolderTemplate fromBytes = FolderTemplate.read(("﻿" + text).getBytes(StandardCharsets.UTF_8))
                    .require();

            assertThat(fromBytes).isEqualTo(fromText).hasSameHashCodeAs(fromText);
            assertThat(fromText.folders().getFirst().line()).isEqualTo(3);
        }

        @Test
        @DisplayName("keeps names in any script and with a sign in the middle")
        void unicodeNames() {
            final FolderTemplate template = FolderTemplate.read("""
                    name: 地域
                    folders:
                      - name: "Fragen?"
                      - name: 港 🏯
                      - name: a.b
                    """).require();

            assertThat(template.folders()).extracting(folder -> folder.name().text())
                    .containsExactly("Fragen?", "港 🏯", "a.b");
        }

        @Test
        @DisplayName("allows the same name in different places")
        void sameNameElsewhere() {
            assertThat(FolderTemplate.read("""
                    name: Twice
                    folders:
                      - name: A
                        folders: [{ name: Art }]
                      - name: B
                        folders: [{ name: Art }]
                    """).ok()).isTrue();
        }
    }

    @Nested
    @DisplayName("the file as a whole")
    final class Whole {

        @Test
        @DisplayName("a syntax error names the parser's line and column")
        void syntax() {
            final TemplateProblem problem = single("name: Broken\nfolders:\n  - name: [unclosed\n");

            assertThat(problem.kind()).isEqualTo(Kind.SYNTAX);
            assertThat(problem.line()).isEqualTo(4);
            assertThat(problem.path()).isEmpty();
            assertThat(problem.arguments()).containsKey("detail");
            assertThat(problem.message()).startsWith("The text is not valid YAML here");
        }

        @ParameterizedTest
        @ValueSource(strings = {"flow", "dashes", "indentation"})
        @DisplayName("a text nesting far deeper than any template is a syntax error, never a broken stack")
        void nestingBomb(@NotNull final String shape) throws InterruptedException {
            final String text = switch (shape) {
                case "flow" -> "name: Deep\nfolders: " + "[".repeat(30_000) + "]".repeat(30_000) + "\n";
                case "dashes" -> "name: Deep\nfolders:\n" + "- ".repeat(30_000) + "x\n";
                default -> {
                    final StringBuilder lines = new StringBuilder("name: Deep\n");
                    for (int level = 0; level < 300; level++) {
                        lines.append(" ".repeat(level)).append("a:\n");
                    }
                    yield lines.toString();
                }
            };
            final AtomicReference<Object> outcome = new AtomicReference<>();
            // A small stack, as a server's request thread may have, would break at once on deep recursion.
            final Thread reader = new Thread(null, () -> {
                try {
                    outcome.set(FolderTemplate.read(text));
                } catch (final Throwable failure) {
                    outcome.set(failure);
                }
            }, "deep-yaml", 512L * 1024L);
            reader.start();
            reader.join(TimeUnit.SECONDS.toMillis(Patience.seconds(30)));

            assertThat(reader.isAlive()).as("the reader finished").isFalse();
            assertThat(outcome.get()).isInstanceOf(FolderTemplateCheck.class);
            final List<TemplateProblem> problems = ((FolderTemplateCheck) outcome.get()).problems();
            assertThat(problems).singleElement().satisfies(problem -> {
                assertThat(problem.kind()).isEqualTo(Kind.SYNTAX);
                assertThat(problem.arguments().get("detail")).contains("nests more than " + YamlNesting.MAX);
            });
        }

        @Test
        @DisplayName("brackets inside names, quotes and comments are no nesting")
        void bracketsInTextsAreNoNesting() {
            final String names = "[".repeat(YamlNesting.MAX + 10);
            final FolderTemplateCheck check = FolderTemplate.read("name: \"" + names + "\"\n# " + names + "\n"
                    + "folders:\n  - name: 'x" + names + "'\n");

            assertThat(check.problems()).extracting(TemplateProblem::kind).doesNotContain(Kind.SYNTAX);
        }

        @Test
        @DisplayName("a tab used for indentation is a syntax error at the tab")
        void tab() {
            final TemplateProblem problem = single("name: Tabs\nfolders:\n\t- name: A\n");

            assertThat(problem.kind()).isEqualTo(Kind.SYNTAX);
            assertThat(problem.line()).isEqualTo(3);
            assertThat(problem.column()).isEqualTo(1);
            assertThat(problem.excerpt()).isEqualTo("\t- name: A");
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "# only a comment\n", "   \n\n"})
        @DisplayName("a file without content is empty")
        void empty(@NotNull final String yaml) {
            assertThat(single(yaml).kind()).isEqualTo(Kind.EMPTY);
        }

        @Test
        @DisplayName("a file over the limit is refused before it is parsed, at the limit it is read")
        void size() {
            final String head = "name: Big\nfolders:\n  - name: A\n# ";
            final String atLimit = head + "x".repeat(FolderTemplate.MAX_BYTES - head.length());
            assertThat(atLimit.getBytes(StandardCharsets.UTF_8)).hasSize(FolderTemplate.MAX_BYTES);
            assertThat(FolderTemplate.read(atLimit).ok()).isTrue();

            final TemplateProblem problem = single(atLimit + "x");
            assertThat(problem.kind()).isEqualTo(Kind.TOO_LARGE);
            assertThat(problem.arguments()).isEqualTo(Map.of("bytes", "65537", "max", "65536"));
            assertThat(FolderTemplate.read((atLimit + "é").getBytes(StandardCharsets.UTF_8)).problems())
                    .extracting(TemplateProblem::kind).containsExactly(Kind.TOO_LARGE);
        }

        @Test
        @DisplayName("bytes that are no UTF-8 are an encoding problem")
        void encoding() {
            final List<TemplateProblem> problems = FolderTemplate.read(new byte[] {'n', 'a', (byte) 0xC3, '\n'})
                    .problems();

            assertThat(problems).extracting(TemplateProblem::kind).containsExactly(Kind.ENCODING);
        }

        @Test
        @DisplayName("the root must be a mapping")
        void rootType() {
            final TemplateProblem problem = single("- name: A\n");

            assertThat(problem.kind()).isEqualTo(Kind.WRONG_TYPE);
            assertThat(problem.arguments()).isEqualTo(Map.of("expected", "mapping", "found", "list"));
            assertThat(problem.message()).isEqualTo("Expected a mapping of fields here, but found a list");
        }

        @Test
        @DisplayName("an anchor is refused at the anchor, and its alias is not walked twice")
        void anchors() {
            final TemplateProblem problem = single("""
                    name: Aliased
                    folders:
                      - &art { name: Art }
                      - *art
                    """);

            assertThat(problem.kind()).isEqualTo(Kind.ANCHOR);
            assertThat(problem.line()).isEqualTo(3);
            assertThat(problem.column()).isEqualTo(5);
            assertThat(problem.path()).isEqualTo("/folders/0");
        }

        @Test
        @DisplayName("an alias bomb is refused quickly")
        void aliasBomb() {
            final StringBuilder yaml = new StringBuilder("a: &a [x, x, x, x, x, x, x, x, x]\n");
            for (char letter = 'b'; letter <= 'j'; letter++) {
                final char previous = (char) (letter - 1);
                yaml.append(letter).append(": &").append(letter).append(" [*").append(previous).append(", *")
                        .append(previous).append(", *").append(previous).append(", *").append(previous).append("]\n");
            }

            assertThat(FolderTemplate.read(yaml.toString()).ok()).isFalse();
        }
    }

    @Nested
    @DisplayName("fields")
    final class Fields {

        @Test
        @DisplayName("a misspelled field is unknown and names the field it resembles")
        void unknownWithSuggestion() {
            final TemplateProblem problem = single("name: X\nfolder:\n  - name: A\nfolders:\n  - name: A\n");

            assertThat(problem.kind()).isEqualTo(Kind.UNKNOWN_FIELD);
            assertThat(problem.line()).isEqualTo(2);
            assertThat(problem.column()).isEqualTo(1);
            assertThat(problem.path()).isEqualTo("/folder");
            assertThat(problem.arguments()).containsEntry("suggestion", "folders").containsEntry("field", "folder");
            assertThat(problem.message()).isEqualTo("The field folder is not part of the format; did you mean "
                    + "folders?");
        }

        @Test
        @DisplayName("an unknown field nothing resembles lists the fields of its place")
        void unknownWithoutSuggestion() {
            final TemplateProblem problem = single("name: X\nfolders:\n  - name: A\n    colour: red\n");

            assertThat(problem.path()).isEqualTo("/folders/0/colour");
            assertThat(problem.arguments()).doesNotContainKey("suggestion")
                    .containsEntry("allowed", "name, translations, modules, folders");
            assertThat(problem.excerpt()).isEqualTo("    colour: red");
            assertThat(problem.column()).isEqualTo(5);
        }

        @Test
        @DisplayName("a field in other case is suggested in its own spelling")
        void caseSuggestion() {
            assertThat(single("Name: X\nname: X\nfolders: [{name: A}]\n").arguments()).containsEntry("suggestion",
                    "name");
        }

        @Test
        @DisplayName("missing name and folders are each named at the mapping")
        void missing() {
            final List<TemplateProblem> problems = problems("description: Only this\n");

            assertThat(problems).extracting(TemplateProblem::kind).containsExactly(Kind.MISSING_FIELD,
                    Kind.MISSING_FIELD);
            assertThat(problems).extracting(problem -> problem.arguments().get("field"))
                    .containsExactlyInAnyOrder("name", "folders");
            assertThat(problems).allSatisfy(problem -> assertThat(problem.line()).isEqualTo(1));
        }

        @Test
        @DisplayName("a folder without a name is named at the folder")
        void folderWithoutName() {
            final TemplateProblem problem = single("name: X\nfolders:\n  - modules: [core.translation]\n");

            assertThat(problem.kind()).isEqualTo(Kind.MISSING_FIELD);
            assertThat(problem.path()).isEqualTo("/folders/0");
            assertThat(problem.line()).isEqualTo(3);
            assertThat(problem.column()).isEqualTo(5);
        }

        @Test
        @DisplayName("a misspelled required field is reported once, as the field it resembles")
        void misspelledRequiredField() {
            final TemplateProblem problem = single("name: X\nfolders:\n  - nmae: A\n");

            assertThat(problem.kind()).isEqualTo(Kind.UNKNOWN_FIELD);
            assertThat(problem.arguments()).containsEntry("suggestion", "name");
            assertThat(problems("name: X\nfolders:\n  - modules: []\n    folders: [{ nmae: A }]\n"))
                    .extracting(TemplateProblem::kind).containsExactly(Kind.MISSING_FIELD, Kind.UNKNOWN_FIELD);
        }

        @Test
        @DisplayName("a field written twice names the line of the first")
        void duplicate() {
            final TemplateProblem problem = single("name: X\nfolders: [{name: A}]\nname: Y\n");

            assertThat(problem.kind()).isEqualTo(Kind.DUPLICATE_FIELD);
            assertThat(problem.line()).isEqualTo(3);
            assertThat(problem.arguments()).isEqualTo(Map.of("field", "name", "firstLine", "1"));
        }

        @Test
        @DisplayName("an empty list of folders at the top is refused, below it is allowed")
        void emptyFolders() {
            assertThat(single("name: X\nfolders: []\n").kind()).isEqualTo(Kind.LIST_EMPTY);
            assertThat(FolderTemplate.read("name: X\nfolders:\n  - name: A\n    folders: []\n").ok()).isTrue();
        }

        @Test
        @DisplayName("a format other than 1 is unsupported, a format that is no number is the wrong type")
        void format() {
            final TemplateProblem two = single("format: 2\nname: X\nfolders: [{name: A}]\n");
            assertThat(two.kind()).isEqualTo(Kind.FORMAT_UNSUPPORTED);
            assertThat(two.arguments()).isEqualTo(Map.of("found", "2", "supported", "1"));
            assertThat(two.column()).isEqualTo(9);

            final TemplateProblem text = single("format: one\nname: X\nfolders: [{name: A}]\n");
            assertThat(text.kind()).isEqualTo(Kind.WRONG_TYPE);
            assertThat(text.arguments()).containsEntry("expected", "number").containsEntry("found", "text");
        }
    }

    @Nested
    @DisplayName("texts")
    final class Texts {

        @Test
        @DisplayName("a number where a name belongs says to quote it")
        void numberAsName() {
            final TemplateProblem problem = single("name: X\nfolders:\n  - name: 2024\n");

            assertThat(problem.kind()).isEqualTo(Kind.WRONG_TYPE);
            assertThat(problem.arguments()).isEqualTo(Map.of("expected", "text", "found", "number"));
            assertThat(problem.message()).isEqualTo("Expected a text here, but found a number; put it in quotes, such "
                    + "as \"2024\"");
            assertThat(problem.line()).isEqualTo(3);
            assertThat(problem.column()).isEqualTo(11);
            assertThat(problem.describe()).isEqualTo("""
                    line 3, column 11: Expected a text here, but found a number; put it in quotes, such as "2024"
                          - name: 2024
                                  ^""");
        }

        @Test
        @DisplayName("an empty value is nothing, true is a yes-no value")
        void nothingAndYesNo() {
            assertThat(single("name:\nfolders: [{name: A}]\n").arguments()).containsEntry("found", "nothing");
            assertThat(single("name: true\nfolders: [{name: A}]\n").arguments()).containsEntry("found", "yes-no");
            assertThat(single("name: !thing X\nfolders: [{name: A}]\n").arguments()).containsEntry("found",
                    "tagged");
        }

        @Test
        @DisplayName("a blank text is refused")
        void blank() {
            assertThat(single("name: \"  \"\nfolders: [{name: A}]\n").kind()).isEqualTo(Kind.TEXT_BLANK);
        }

        @Test
        @DisplayName("a template name may have 64 characters, not 65")
        void nameLength() {
            assertThat(FolderTemplate.read("name: " + "n".repeat(64) + "\nfolders: [{name: A}]\n").ok()).isTrue();
            final TemplateProblem problem = single("name: " + "n".repeat(65) + "\nfolders: [{name: A}]\n");
            assertThat(problem.kind()).isEqualTo(Kind.TEXT_TOO_LONG);
            assertThat(problem.arguments()).isEqualTo(Map.of("length", "65", "max", "64"));
        }

        @Test
        @DisplayName("a folder name may have 100 UTF-16 units, so 50 emoji fit and 51 do not")
        void folderNameLength() {
            assertThat(FolderTemplate.read("name: X\nfolders: [{name: " + "f".repeat(100) + "}]\n").ok()).isTrue();
            assertThat(single("name: X\nfolders: [{name: " + "f".repeat(101) + "}]\n").kind())
                    .isEqualTo(Kind.TEXT_TOO_LONG);
            assertThat(FolderTemplate.read("name: X\nfolders: [{name: " + "😀".repeat(50) + "}]\n").ok()).isTrue();
            assertThat(single("name: X\nfolders: [{name: " + "😀".repeat(51) + "}]\n").kind())
                    .isEqualTo(Kind.TEXT_TOO_LONG);
        }

        @Test
        @DisplayName("a description may have 200 characters")
        void descriptionLength() {
            assertThat(FolderTemplate.read("name: X\ndescription: " + "d".repeat(200) + "\nfolders: [{name: A}]\n")
                    .ok()).isTrue();
            assertThat(single("name: X\ndescription: " + "d".repeat(201) + "\nfolders: [{name: A}]\n").kind())
                    .isEqualTo(Kind.TEXT_TOO_LONG);
        }

        @Test
        @DisplayName("a line break or a tab inside a text is a control character")
        void control() {
            assertThat(single("name: \"Two\\nlines\"\nfolders: [{name: A}]\n").kind()).isEqualTo(Kind.TEXT_CONTROL);
            assertThat(single("name: X\nfolders: [{name: \"A\\tB\"}]\n").kind()).isEqualTo(Kind.TEXT_CONTROL);
        }
    }

    @Nested
    @DisplayName("folder names")
    final class FolderNames {

        @ParameterizedTest
        @ValueSource(strings = {"a/b", "a\\\\b"})
        @DisplayName("a separator is refused and named")
        void separators(@NotNull final String name) {
            final TemplateProblem problem = single("name: X\nfolders:\n  - name: \"" + name + "\"\n");

            assertThat(problem.kind()).isEqualTo(Kind.NAME_SEPARATOR);
            assertThat(problem.arguments().get("character")).isIn("/", "\\");
        }

        @ParameterizedTest
        @ValueSource(strings = {".", "..", "..."})
        @DisplayName("a name made only of dots is refused")
        void dots(@NotNull final String name) {
            assertThat(single("name: X\nfolders:\n  - name: \"" + name + "\"\n").kind()).isEqualTo(Kind.NAME_DOTS);
        }

        @ParameterizedTest
        @ValueSource(strings = {" A", "A ", "　A"})
        @DisplayName("white space at either end is refused")
        void spaces(@NotNull final String name) {
            assertThat(single("name: X\nfolders:\n  - name: \"" + name + "\"\n").kind())
                    .isEqualTo(Kind.NAME_SPACE_AT_END);
        }

        @Test
        @DisplayName("two names in one place that differ only in case are taken, at the second, naming the first")
        void taken() {
            final TemplateProblem problem = single("""
                    name: X
                    folders:
                      - name: Harbor
                      - name: harbor
                    """);

            assertThat(problem.kind()).isEqualTo(Kind.NAME_TAKEN);
            assertThat(problem.line()).isEqualTo(4);
            assertThat(problem.column()).isEqualTo(11);
            assertThat(problem.path()).isEqualTo("/folders/1/name");
            assertThat(problem.arguments()).isEqualTo(Map.of("name", "harbor", "firstLine", "3", "language", ""));
        }

        @Test
        @DisplayName("composed and decomposed spellings of one name are the same name")
        void normalized() {
            assertThat(single("name: X\nfolders:\n  - name: \"Café\"\n  - name: \"Café\"\n").kind())
                    .isEqualTo(Kind.NAME_TAKEN);
        }

        @Test
        @DisplayName("two names that only meet in one language are taken in that language")
        void takenInALanguage() {
            final TemplateProblem problem = single("""
                    name: X
                    folders:
                      - name: Harbor
                        translations: { de: Hafen }
                      - name: Port
                        translations: { de: hafen }
                    """);

            assertThat(problem.kind()).isEqualTo(Kind.NAME_TAKEN);
            assertThat(problem.arguments()).containsEntry("language", "de").containsEntry("name", "hafen");
            assertThat(problem.message()).contains(" in de ");
        }

        @Test
        @DisplayName("a translated name falls back to the name as written in that language")
        void takenByFallback() {
            assertThat(single("""
                    name: X
                    folders:
                      - name: Hafen
                      - name: Harbor
                        translations: { de: Hafen }
                    """).arguments()).containsEntry("language", "de");
        }

        @Test
        @DisplayName("a translation of a name follows the same rules")
        void translatedNameRules() {
            final TemplateProblem problem = single("""
                    name: X
                    folders:
                      - name: A
                        translations: { de: "a/b" }
                    """);

            assertThat(problem.kind()).isEqualTo(Kind.NAME_SEPARATOR);
            assertThat(problem.path()).isEqualTo("/folders/0/translations/de");
        }
    }

    @Nested
    @DisplayName("translations")
    final class Translations {

        @Test
        @DisplayName("a key that is no language tag is refused")
        void badTag() {
            final TemplateProblem problem = single("""
                    name: X
                    translations:
                      de_DE: { name: Y }
                    folders: [{name: A}]
                    """);

            assertThat(problem.kind()).isEqualTo(Kind.LANGUAGE_TAG);
            assertThat(problem.arguments()).isEqualTo(Map.of("tag", "de_DE"));
            assertThat(problem.line()).isEqualTo(3);
            assertThat(problem.column()).isEqualTo(3);
        }

        @Test
        @DisplayName("two tags differing in case are the same language")
        void sameLanguage() {
            final TemplateProblem problem = single("""
                    name: X
                    folders:
                      - name: A
                        translations: { pt-BR: B, pt-br: C }
                    """);

            assertThat(problem.kind()).isEqualTo(Kind.LANGUAGE_DUPLICATE);
            assertThat(problem.arguments()).isEqualTo(Map.of("tag", "pt-br", "first", "pt-BR"));
        }

        @Test
        @DisplayName("an empty translation is refused, as is a description with nothing to translate")
        void emptyAndWithoutDefault() {
            assertThat(single("name: X\ntranslations: { de: {} }\nfolders: [{name: A}]\n").kind())
                    .isEqualTo(Kind.TRANSLATION_EMPTY);
            assertThat(single("name: X\ntranslations: { de: { description: Y } }\nfolders: [{name: A}]\n").kind())
                    .isEqualTo(Kind.TRANSLATION_WITHOUT_DEFAULT);
        }

        @Test
        @DisplayName("a translation of the template has only name and description")
        void translationFields() {
            assertThat(single("name: X\ntranslations: { de: { nmae: Y, name: Z } }\nfolders: [{name: A}]\n")
                    .arguments()).containsEntry("suggestion", "name");
        }
    }

    @Nested
    @DisplayName("modules")
    final class Modules {

        @Test
        @DisplayName("a module id of the wrong form is refused")
        void badId() {
            final TemplateProblem problem = single("name: X\nfolders:\n  - name: A\n    modules: [Translation]\n");

            assertThat(problem.kind()).isEqualTo(Kind.MODULE_ID);
            assertThat(problem.arguments()).isEqualTo(Map.of("id", "Translation"));
            assertThat(problem.column()).isEqualTo(15);
        }

        @Test
        @DisplayName("a module named twice in one folder names the first line")
        void twice() {
            final TemplateProblem problem = single("""
                    name: X
                    folders:
                      - name: A
                        modules:
                          - core.translation
                          - core.translation
                    """);

            assertThat(problem.kind()).isEqualTo(Kind.MODULE_DUPLICATE);
            assertThat(problem.arguments()).isEqualTo(Map.of("id", "core.translation", "firstLine", "5"));
        }

        @Test
        @DisplayName("a folder names 16 modules, not 17")
        void limit() {
            final StringBuilder sixteen = new StringBuilder();
            for (int index = 0; index < 16; index++) {
                sixteen.append(index == 0 ? "" : ", ").append("acme.m").append(index);
            }
            assertThat(FolderTemplate.read("name: X\nfolders:\n  - name: A\n    modules: [" + sixteen + "]\n").ok())
                    .isTrue();
            assertThat(single("name: X\nfolders:\n  - name: A\n    modules: [" + sixteen + ", acme.extra]\n").kind())
                    .isEqualTo(Kind.TOO_MANY_MODULES);
        }
    }

    @Nested
    @DisplayName("limits")
    final class Limits {

        /**
         * Writes a chain of folders, one inside the other.
         *
         * @param depth how many folders
         * @return the template's text
         */
        @NotNull
        private static String chain(final int depth) {
            final StringBuilder yaml = new StringBuilder("name: Deep\nfolders:\n");
            for (int level = 0; level < depth; level++) {
                final String indent = "  ".repeat(level * 2);
                yaml.append(indent).append("  - name: L").append(level + 1).append('\n');
                if (level + 1 < depth) {
                    yaml.append(indent).append("    folders:\n");
                }
            }
            return yaml.toString();
        }

        @Test
        @DisplayName("folders nest 12 deep, not 13")
        void depth() {
            assertThat(FolderTemplate.read(chain(12)).ok()).isTrue();
            final TemplateProblem problem = single(chain(13));
            assertThat(problem.kind()).isEqualTo(Kind.TOO_DEEP);
            assertThat(problem.arguments()).isEqualTo(Map.of("depth", "13", "max", "12"));
            assertThat(problem.excerpt()).contains("name: L13");
        }

        @Test
        @DisplayName("a template holds 200 folders, not 201, and says so once")
        void count() {
            final StringBuilder two = new StringBuilder("name: Many\nfolders:\n");
            for (int index = 0; index < 200; index++) {
                two.append("  - name: F").append(index).append('\n');
            }
            assertThat(FolderTemplate.read(two.toString()).require().folderCount()).isEqualTo(200);
            final List<TemplateProblem> problems = problems(two + "  - name: G1\n  - name: G2\n");
            assertThat(problems).singleElement().satisfies(problem -> {
                assertThat(problem.kind()).isEqualTo(Kind.TOO_MANY_FOLDERS);
                assertThat(problem.line()).isEqualTo(203);
            });
        }
    }

    @Nested
    @DisplayName("the outcome")
    final class Outcome {

        @Test
        @DisplayName("lists every problem in file order")
        void everyProblemInOrder() {
            final List<TemplateProblem> problems = problems("""
                    folders:
                      - name: "a/b"
                      - name: 7
                        colour: red
                    """);

            assertThat(problems).extracting(TemplateProblem::kind).containsExactly(Kind.MISSING_FIELD,
                    Kind.NAME_SEPARATOR, Kind.WRONG_TYPE, Kind.UNKNOWN_FIELD);
            assertThat(problems).extracting(TemplateProblem::line).containsExactly(1, 2, 3, 4);
        }

        @Test
        @DisplayName("require fails with every problem described")
        void require() {
            final FolderTemplateCheck check = FolderTemplate.read("name: X\nfolders: [{name: 7}]\n");

            assertThatThrownBy(check::require).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("The folder template has problems:\nline 2, column 18: Expected a text");
        }

        @Test
        @DisplayName("a check holds a template or problems, never both")
        void exclusive() {
            final FolderTemplate template = FolderTemplate.read("name: X\nfolders: [{name: A}]\n").require();
            final TemplateProblem problem = new TemplateProblem(1, 1, "", Kind.EMPTY, Map.of(), "Empty", "");

            assertThatThrownBy(() -> new FolderTemplateCheck(template, List.of(problem)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new FolderTemplateCheck(null, List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("a problem counts from 1, cuts a long excerpt and sorts its arguments")
        void problemContract() {
            assertThatThrownBy(() -> new TemplateProblem(0, 1, "", Kind.EMPTY, Map.of(), "Empty", ""))
                    .isInstanceOf(IllegalArgumentException.class);
            final TemplateProblem problem = new TemplateProblem(1, 1, "", Kind.EMPTY, Map.of("b", "2", "a", "1"),
                    "Empty", "x".repeat(400));
            assertThat(problem.excerpt()).hasSize(TemplateProblem.MAX_EXCERPT);
            assertThat(problem.arguments().keySet()).containsExactly("a", "b");
            assertThat(Kind.NAME_TAKEN.code()).isEqualTo("name-taken");
        }

        @Test
        @DisplayName("null is rejected")
        void nulls() {
            assertThatThrownBy(() -> FolderTemplate.read((String) null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> FolderTemplate.read((byte[]) null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> FolderTemplate.entry(null)).isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("a module's template lives below META-INF/parison/folder-templates")
        void entry() {
            assertThat(FolderTemplate.entry("by-region")).isEqualTo("META-INF/parison/folder-templates/by-region.yaml");
        }
    }
}
