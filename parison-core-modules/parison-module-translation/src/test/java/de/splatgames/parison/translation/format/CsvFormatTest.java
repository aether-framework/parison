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

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationTable;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests writing a translation table as CSV and reading a CSV back into it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CsvFormatTest {

    /**
     * The format under test.
     */
    private static final CsvFormat FORMAT = new CsvFormat();

    /**
     * The CSV of {@link Fixtures#table()}.
     */
    private static final String CSV = csv("key,en,de,ja,note,speaker,max_length",
            "menu.start,\"Start, now\",\"Los \"\"jetzt\"\"\",スタート,Main menu button,,",
            "menu.quit,Quit,,,,,");

    @Test
    @DisplayName("writes one table with key, the locales in order, note, speaker and maximum length")
    void writesTable() {
        final FileSet files = FORMAT.write(Fixtures.table());

        assertThat(files.paths()).containsExactly("translations.csv");
        assertThat(files.text("translations.csv")).isEqualTo(CSV);
        assertThat(FORMAT.name()).isEqualTo("csv");
        assertThat(FORMAT.canRead()).isTrue();
    }

    @Test
    @DisplayName("reads its own output back to the same table, keeping every id")
    void readsOwnOutput() {
        assertThat(FORMAT.read(FORMAT.write(Fixtures.table()), Fixtures.table()).result())
                .hasValue(Fixtures.table());
    }

    @Test
    @DisplayName("updates existing entries, adds new keys, keeps unmentioned entries and locales")
    void appliesTranslatorFile() {
        final TranslationTable result = read(csv("key,ja,note", "menu.quit,終了,", "menu.options,オプション,New", ",,"))
                .result().orElseThrow();

        assertThat(result.entries()).hasSize(3);
        assertThat(result.entry("menu.start")).hasValue(Fixtures.table().entries().getFirst());
        final TranslationTable.Entry quit = result.entry("menu.quit").orElseThrow();
        assertThat(quit.id()).isEqualTo(Fixtures.QUIT_ID);
        assertThat(quit.texts()).containsExactly(Map.entry("en", TranslationTable.Text.of("Quit")),
                Map.entry("ja", written("終了", "b3eb37acb66ba4bb")));
        final TranslationTable.Entry options = result.entries().getLast();
        assertThat(options.key()).isEqualTo("menu.options");
        assertThat(StableIds.isValid(options.id())).isTrue();
        assertThat(options.texts()).containsExactly(Map.entry("ja", TranslationTable.Text.of("オプション")));
        assertThat(options.note()).hasValue("New");
    }

    @Test
    @DisplayName("removes a text with an empty cell and keeps the note when the file has no note column")
    void removesTextsWithEmptyCells() {
        final TranslationTable result = read("key,de\r\nmenu.start,\r\n").result().orElseThrow();
        final TranslationTable.Entry start = result.entry("menu.start").orElseThrow();

        assertThat(start.texts()).containsOnlyKeys("en", "ja");
        assertThat(start.note()).hasValue("Main menu button");
        assertThat(read("key,note\r\nmenu.start,\r\n").result().orElseThrow().entry("menu.start").orElseThrow()
                .note()).isEqualTo(Optional.empty());
    }

    @Test
    @DisplayName("reports every kind of malformed file with file and row and applies nothing")
    void reportsProblems() {
        assertThat(FORMAT.read(FileSet.empty(), Fixtures.table()).error())
                .hasValue("The file translations.csv is missing");
        assertThat(read("").error()).hasValue("translations.csv is empty; the first row must be the header");
        assertThat(read("\"open").error())
                .hasValue("translations.csv: Line 1, column 1: the quoted field starting here never ends");
        assertThat(read("id,en\r\n").error())
                .hasValue("translations.csv, row 1: the first column must be \"key\", not \"id\"");
        assertThat(read("key,fr\r\n").error()).hasValue("translations.csv, row 1: the column \"fr\" is not a locale "
                + "of the table [en, de, ja]; add the locale in Parison first");
        assertThat(read("key,en,en\r\n").error())
                .hasValue("translations.csv, row 1: the column \"en\" appears twice");
        assertThat(read("key,en\r\na\r\n").error())
                .hasValue("translations.csv, row 2: the row has 1 cells, the header has 2");
        assertThat(read("key,en\r\nbad key,x\r\n").error()).hasValue("translations.csv, row 2: invalid key "
                + "\"bad key\"; use 1 to 200 ASCII letters, digits and . _ - : /");
        assertThat(read("key,en\r\na,x\r\na,y\r\n").error())
                .hasValue("translations.csv, row 3: the key a appears twice");
    }

    @Test
    @DisplayName("writes texts only, with speaker and maximum length, and reads them back with every state kept")
    void keepsStatesThroughARoundTrip() {
        final TranslationTable table = Fixtures.stateful();

        final FileSet files = FORMAT.write(table);

        assertThat(files.text("translations.csv")).isEqualTo(csv("key,en,de,ja,note,speaker,max_length",
                "menu.start,Start,Starten,スタート,Main menu button,,12",
                "menu.quit,Quit,Beenden  ,,,,",
                "dialog.fire,Fire!,Feuer,火を灯せ,,Mira,"));
        assertThat(FORMAT.read(files, table).result()).hasValue(table);
    }

    @Test
    @DisplayName("an edited translation is written against the row's source, confirmed, unapproved and not sent back")
    void editsTranslations() {
        final TranslationTable result = FORMAT.read(file("key,de,ja", "menu.start,Los,スタート!"),
                Fixtures.stateful()).result().orElseThrow();
        final TranslationTable.Entry start = result.entry("menu.start").orElseThrow();

        assertThat(start.texts().get("de")).isEqualTo(written("Los", "e4bb9f1ece9af926"));
        assertThat(start.texts().get("ja")).isEqualTo(new TranslationTable.Text("スタート!",
                Optional.of("e4bb9f1ece9af926"), false, Optional.empty(), List.of(), Optional.empty(),
                Fixtures.stateful().entry("menu.start").orElseThrow().texts().get("ja").unknownFields()));
        assertThat(result.state(start, "de")).isEqualTo(TextState.REVIEW);
        assertThat(result.entries().get(1)).isEqualTo(Fixtures.stateful().entries().get(1));
    }

    @Test
    @DisplayName("a changed source outdates the translations and keeps the old source for them")
    void outdatesTranslationsOfAChangedSource() {
        final TranslationTable result = FORMAT.read(file("key,en", "menu.start,Begin", "menu.quit,Leave"),
                Fixtures.stateful()).result().orElseThrow();
        final TranslationTable.Entry start = result.entry("menu.start").orElseThrow();
        final TranslationTable.Entry quit = result.entry("menu.quit").orElseThrow();

        assertThat(result.state(start, "de")).isEqualTo(TextState.OUTDATED);
        assertThat(result.state(start, "ja")).isEqualTo(TextState.OUTDATED);
        assertThat(start.earlierSources()).containsExactly(Map.entry("e4bb9f1ece9af926", "Start"));
        assertThat(start.texts().get("de").approved()).hasValue(TextHash.of("Starten"));
        assertThat(quit.texts().get("de").basis()).as("an unknown basis counted as the old source")
                .hasValue("b3eb37acb66ba4bb");
        assertThat(result.state(quit, "de")).isEqualTo(TextState.OUTDATED);
        assertThat(quit.earlierSources()).containsExactly(Map.entry("b3eb37acb66ba4bb", "Quit"));

        final TranslationTable back = FORMAT.read(file("key,en", "menu.start,Start"), result).result()
                .orElseThrow();
        assertThat(back.state(back.entry("menu.start").orElseThrow(), "de")).as("current again").isEqualTo(
                TextState.DONE);
        assertThat(back.entry("menu.start").orElseThrow().earlierSources()).as("pruned").isEmpty();
    }

    @Test
    @DisplayName("a translation that changes with its source in one row is written against the new source")
    void writesTranslationsAgainstTheRowsSource() {
        final TranslationTable result = FORMAT.read(file("key,en,de", "menu.quit,Leave,Verlassen"),
                Fixtures.table()).result().orElseThrow();
        final TranslationTable.Entry quit = result.entry("menu.quit").orElseThrow();

        assertThat(quit.texts().get("de")).isEqualTo(written("Verlassen", "fc6e4a408d56be96"));
        assertThat(quit.earlierSources()).isEmpty();
        assertThat(result.state(quit, "de")).isEqualTo(TextState.DONE);
    }

    @Test
    @DisplayName("reads speaker and maximum length, clears them with empty cells, and leaves them without the columns")
    void readsSpeakerAndMaxLength() {
        final TranslationTable result = FORMAT.read(file("key,speaker,max_length", "menu.start,Ansager,40",
                "dialog.fire,,"), Fixtures.stateful()).result().orElseThrow();

        assertThat(result.entry("menu.start").orElseThrow().speaker()).hasValue("Ansager");
        assertThat(result.entry("menu.start").orElseThrow().maxLength()).hasValue(40);
        assertThat(result.entry("dialog.fire").orElseThrow().speaker()).isEmpty();
        assertThat(result.entry("dialog.fire").orElseThrow().maxLength()).isEmpty();
        final TranslationTable without = FORMAT.read(file("key,en,note", "dialog.fire,Fire!,Shouted"),
                Fixtures.stateful()).result().orElseThrow();
        assertThat(without.entry("dialog.fire").orElseThrow().speaker()).hasValue("Mira");
        assertThat(without.entry("menu.start").orElseThrow().maxLength()).hasValue(12);
    }

    @Test
    @DisplayName("reads a file written before the speaker and maximum length columns")
    void readsFilesWithoutTheNewColumns() {
        final String old = csv("key,en,de,ja,note", "menu.start,Start,Starten,スタート,Main menu button",
                "menu.quit,Quit,\"Beenden  \",,", "dialog.fire,Fire!,Feuer,火を灯せ,");

        assertThat(FORMAT.read(FileSet.builder().text("translations.csv", old).build(), Fixtures.stateful())
                .result()).hasValue(Fixtures.stateful());
    }

    @Test
    @DisplayName("reports a speaker or maximum length it cannot read, naming the row")
    void reportsBadSpeakerAndMaxLength() {
        assertThat(read(csv("key,speaker", "menu.start,\"a\nb\"")).error()).hasValue("translations.csv, row 2: "
                + "invalid speaker \"a\nb\"; use 1 to 100 characters without line breaks or tabs");
        assertThat(read(csv("key,speaker", "menu.start," + "s".repeat(101))).error()).isPresent();
        assertThat(read(csv("key,speaker", "menu.start," + "s".repeat(100))).error()).isEmpty();
        for (final String bad : List.of("0", "10001", "-1", "1.5", "+3", " 3", "１２", "99999999999")) {
            assertThat(read(csv("key,max_length", "menu.start," + bad)).error()).as(bad).hasValue(
                    "translations.csv, row 2: invalid max_length \"" + bad + "\"; use a whole number from 1 to "
                            + "10000");
        }
        assertThat(read(csv("key,max_length", "menu.start,10000")).result().orElseThrow().entry("menu.start")
                .orElseThrow().maxLength()).hasValue(10_000);
        assertThat(read(csv("key,max_length,max_length")).error())
                .hasValue("translations.csv, row 1: the column \"max_length\" appears twice");
    }

    /**
     * Returns a confirmed text written against a source.
     *
     * @param text  the text
     * @param basis the hash of the source
     * @return the text
     */
    @NotNull
    private static TranslationTable.Text written(@NotNull final String text, @NotNull final String basis) {
        return new TranslationTable.Text(text, Optional.of(basis), false, Optional.empty(), List.of(),
                Optional.empty(), Map.of());
    }

    /**
     * Returns a file set with one CSV file of the given lines.
     *
     * @param lines the lines
     * @return the files
     */
    @NotNull
    private static FileSet file(@NotNull final String... lines) {
        return FileSet.builder().text("translations.csv", csv(lines)).build();
    }

    /**
     * Joins lines into CSV text, each line ending with CR LF as the format writes it.
     *
     * @param lines the lines
     * @return the text
     */
    @NotNull
    private static String csv(@NotNull final String... lines) {
        return String.join("\r\n", lines) + "\r\n";
    }

    /**
     * Reads CSV text into the fixture table.
     *
     * @param csv the CSV text
     * @return the result
     */
    @NotNull
    private static DataResult<TranslationTable> read(@NotNull final String csv) {
        return FORMAT.read(FileSet.builder().text("translations.csv", csv).build(), Fixtures.table());
    }

    @Test
    @DisplayName("always writes its one declared file")
    void declaresItsShape() {
        assertThat(FORMAT.shape()).isEqualTo(ExportShape.file("translations.csv"));
        assertThat(ModuleTester.of(TranslationModule.class).export(TranslationModule.TABLE, CsvFormat.NAME,
                TranslationTable.empty()).paths()).containsExactly("translations.csv");
    }

    @Test
    @DisplayName("reads a file from elsewhere into a new table that takes its languages from the header")
    void readsNewTables() {
        final FileSet files = FileSet.builder().text(CsvFormat.FILE, csv("key,de,note,en,acme.npc:npc",
                "greeting,Hallo,Shown first,Hello,x")).build();

        final TranslationTable table = FORMAT.readNew(files, TranslationTable.empty()).getOrThrow(
                IllegalStateException::new);

        assertThat(table.sourceLocale()).isEqualTo("de");
        assertThat(table.locales()).containsExactly("de", "en");
        assertThat(table.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.texts().get("en").text()).isEqualTo("Hello");
            assertThat(entry.note()).hasValue("Shown first");
        });
        assertThat(FORMAT.readNew(FileSet.builder().text(CsvFormat.FILE, csv("key,note", "a,b")).build(),
                TranslationTable.empty()).error()).hasValue("translations.csv, row 1: the header has no language "
                + "column, such as en or de, after \"key\"");
        assertThat(FORMAT.readNew(FileSet.builder().text(CsvFormat.FILE, csv("id,en", "a,b")).build(),
                TranslationTable.empty()).error()).hasValue("translations.csv, row 1: the first column must be "
                + "\"key\", not \"id\"");
        assertThat(FORMAT.readNew(FileSet.empty(), TranslationTable.empty()).error())
                .hasValue("The file translations.csv is missing");
    }

    @Test
    @DisplayName("Translation recognizes a CSV file whose header starts with key, whatever the file is called")
    void recognizesTables() {
        final ModuleTester tester = ModuleTester.of(TranslationModule.class);

        assertThat(tester.recognize("Sonnenbach/Signposts.CSV", bytes("key,en\nsign.harbor,Harbor\n")))
                .extracting(ModuleTester.Recognized::format).containsExactly(CsvFormat.NAME);
        assertThat(tester.recognize("quoted.csv", bytes("\"key\",\"en\"\n"))).hasSize(1);
        assertThat(tester.recognize("cast.csv", bytes("id,name,speaker\n"))).isEmpty();
        assertThat(tester.recognize("keys.csv", bytes("keys,en\n"))).isEmpty();
        assertThat(tester.recognize("notes.txt", bytes("key,en\n"))).isEmpty();
        assertThat(tester.importFile(TranslationModule.TABLE, "Signposts.csv",
                bytes("\uFEFFkey,en,de\r\nsign.harbor,Harbor,Hafen\r\n")).entries())
                .singleElement().satisfies(entry -> assertThat(entry.texts().get("de").text()).isEqualTo("Hafen"));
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
