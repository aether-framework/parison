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

package de.splatgames.parison.translation.format;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.table.TranslationTable;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the one-file-per-locale YAML export of {@link YamlFormat}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class YamlFormatTest {

    @Test
    @DisplayName("writes one flat file per locale with only the texts of that locale")
    void writesOneFilePerLocale() {
        final YamlFormat format = new YamlFormat();

        final FileSet files = format.write(Fixtures.table());

        assertThat(files.paths()).containsExactly("en.yaml", "de.yaml", "ja.yaml");
        assertThat(files.text("en.yaml")).isEqualTo("menu.start: \"Start, now\"\nmenu.quit: \"Quit\"\n");
        assertThat(files.text("de.yaml")).isEqualTo("menu.start: \"Los \\\"jetzt\\\"\"\n");
        assertThat(files.text("ja.yaml")).isEqualTo("menu.start: \"スタート\"\n");
        assertThat(format.write(TranslationTable.empty()).text("en.yaml")).isEqualTo("{}\n");
        assertThat(format.canRead()).isTrue();
        assertThat(format.shape()).isEqualTo(ExportShape.directory());
    }

    @Test
    @DisplayName("exports every text whatever its state: drafts, outdated and unreviewed translations included")
    void exportsEveryState() {
        final FileSet files = new YamlFormat().write(Fixtures.stateful());

        assertThat(files.text("de.yaml")).isEqualTo("""
                menu.start: "Starten"
                menu.quit: "Beenden  "
                dialog.fire: "Feuer"
                """);
        assertThat(files.text("ja.yaml")).isEqualTo("menu.start: \"スタート\"\ndialog.fire: \"火を灯せ\"\n");
    }

    @Test
    @DisplayName("describes itself in English, German and Japanese")
    void describesItself() {
        final YamlFormat format = new YamlFormat();

        assertThat(format.displayNameTranslations()).containsOnlyKeys("de", "ja");
        assertThat(format.description()).hasValue("One file per language with each key and its text, as game "
                + "engines read them");
        assertThat(format.descriptionTranslations()).containsOnlyKeys("de", "ja");
    }

    @Test
    @DisplayName("reads what it writes back into the same table")
    void roundTrips() {
        final YamlFormat format = new YamlFormat();

        assertThat(format.read(format.write(Fixtures.table()), Fixtures.table()).result())
                .hasValue(Fixtures.table());
        assertThat(format.read(format.write(Fixtures.stateful()), Fixtures.stateful()).result())
                .hasValue(Fixtures.stateful());
    }

    @Test
    @DisplayName("applies changed and new keys and removes a text a locale file leaves out")
    void appliesFiles() {
        final FileSet files = FileSet.builder()
                .text("en.yaml", "menu.start: \"Start, now\"\nmenu.quit: Leave\nmenu.new: New\n")
                .text("de.yaml", "menu:\n  new: Neu\n").build();

        final TranslationTable read = new YamlFormat().read(files, Fixtures.table()).getOrThrow(
                IllegalStateException::new);

        assertThat(read.entries()).extracting(TranslationTable.Entry::key)
                .containsExactly("menu.start", "menu.quit", "menu.new");
        assertThat(read.entries().get(0).id()).isEqualTo(Fixtures.table().entries().get(0).id());
        assertThat(read.entries().get(0).texts()).containsOnlyKeys("en", "ja");
        assertThat(read.entries().get(1).texts().get("en").text()).isEqualTo("Leave");
        assertThat(read.entries().get(2).texts().get("de").text()).isEqualTo("Neu");
    }

    @Test
    @DisplayName("reads files from elsewhere into a new table whose source is the locale with the most keys")
    void readsNewTables() {
        final FileSet files = FileSet.builder()
                .text("de.yml", "menu:\n  start: Los\nlevel: 3\n")
                .text("en.yaml", "menu:\n  start: Start\n  quit: Quit\nlevel: 3\nflag: true\nempty: null\n")
                .text("ja.yaml", "").build();

        final TranslationTable table = new YamlFormat().readNew(files, TranslationTable.empty()).getOrThrow(
                IllegalStateException::new);

        assertThat(table.sourceLocale()).isEqualTo("en");
        assertThat(table.locales()).containsExactly("en", "de", "ja");
        assertThat(table.entries()).extracting(TranslationTable.Entry::key)
                .containsExactly("menu.start", "menu.quit", "level", "flag");
        assertThat(table.entries().get(2).texts().get("de").text()).isEqualTo("3");
        assertThat(table.entries().get(3).texts().get("en").text()).isEqualTo("true");
    }

    @Test
    @DisplayName("a tie on the most keys makes the alphabetically first locale the source")
    void breaksTies() {
        final FileSet files = FileSet.builder().text("fr.yaml", "a: b\n").text("de.yaml", "a: c\n").build();

        assertThat(new YamlFormat().readNew(files, TranslationTable.empty()).getOrThrow(IllegalStateException::new)
                .locales()).containsExactly("de", "fr");
    }

    @Test
    @DisplayName("names the file or key of every problem")
    void namesProblems() {
        final YamlFormat format = new YamlFormat();

        assertThat(format.readNew(files("en.yaml", "a: [1, 2]\n"), TranslationTable.empty()).error())
                .hasValue("en.yaml: the value of a is a list; use a text");
        assertThat(format.readNew(files("en.yaml", "- a\n"), TranslationTable.empty()).error())
                .hasValue("en.yaml is not a mapping from keys to texts");
        assertThat(format.readNew(files("en.yaml", "a: [\n"), TranslationTable.empty()).error().orElseThrow())
                .startsWith("en.yaml is not valid YAML: ");
        assertThat(format.readNew(files("notes.yaml", "a: b\n"), TranslationTable.empty()).error())
                .hasValue("notes.yaml is not a file <locale>.yaml, such as en.yaml");
        assertThat(format.readNew(FileSet.builder().text("en.yaml", "a: b").text("en.yml", "a: c").build(),
                TranslationTable.empty()).error()).hasValue("en.yml: the locale en has two files");
        assertThat(format.readNew(files("en.yaml", "bad key: b\n"), TranslationTable.empty()).error().orElseThrow())
                .startsWith("key bad key: invalid key \"bad key\"");
        assertThat(format.readNew(FileSet.empty(), TranslationTable.empty()).error())
                .hasValue("There is no file <locale>.yaml, such as en.yaml");
        assertThat(format.read(files("fr.yaml", "a: b\n"), Fixtures.table()).error())
                .hasValue("fr.yaml: fr is not a locale of the table [en, de, ja]; add the locale in Parison first");
    }

    @Test
    @DisplayName("Translation recognizes a directory of locale files, and nothing else, as a table")
    void recognizesLocaleDirectories() {
        final ModuleTester tester = ModuleTester.of(TranslationModule.class);
        final Map<String, byte[]> dialogue = new LinkedHashMap<>();
        dialogue.put("en.yaml", bytes("greeting: Hello\n"));
        dialogue.put("de.yml", bytes("greeting: Hallo\n"));

        assertThat(tester.recognizeDirectory(dialogue)).extracting(ModuleTester.Recognized::format)
                .containsExactly(YamlFormat.NAME);
        assertThat(tester.importDirectory(TranslationModule.TABLE, dialogue).locales()).containsExactly("de", "en");
        dialogue.put("notes.txt", bytes("x"));
        assertThat(tester.recognizeDirectory(dialogue)).isEmpty();
        assertThat(tester.recognizeDirectory(Map.of("levels/en.yaml", bytes("a: b")))).isEmpty();
        assertThat(tester.export(TranslationModule.TABLE, YamlFormat.NAME, TranslationTable.empty()).paths())
                .containsExactly("en.yaml");
    }

    /**
     * Returns a file set of one text file.
     *
     * @param path the path
     * @param text the content
     * @return the set
     */
    @NotNull
    private static FileSet files(@NotNull final String path, @NotNull final String text) {
        return FileSet.builder().text(path, text).build();
    }

    /**
     * Encodes a text as UTF-8.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
