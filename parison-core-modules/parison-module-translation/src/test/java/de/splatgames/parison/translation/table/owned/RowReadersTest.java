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

package de.splatgames.parison.translation.table.owned;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Lists every method of the module that reads the rows of a table past {@link ActiveRows}, each with the reason it
 * has to see rows that were set aside.
 *
 * <p>A method that shows, counts, exports or searches rows reads them through {@link ActiveRows} and needs no line
 * here. A new method that reads a table's rows itself fails this test until it either goes through {@link ActiveRows}
 * or is added with its reason.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RowReadersTest {

    /**
     * The sources of the module.
     */
    private static final Path SOURCES = Path.of("src/main/java/de/splatgames/parison/translation");

    /**
     * The files that are the table and the rule themselves.
     */
    private static final Set<String> THEMSELVES = Set.of("table/TranslationTable.java",
            "table/owned/ActiveRows.java");

    /**
     * A read of a table's rows that {@link ActiveRows} did not filter: all rows, the row of a key, or the progress over
     * all rows. {@code Tables.entry} is no such read, since it finds only rows in use.
     */
    private static final Pattern READ = Pattern.compile(
            "\\.entries\\(\\)|::entries\\b|(?<!Tables)\\.entry\\((?!\\)|ChangeKind)|TranslationTable::entry\\b"
                    + "|(?<!ActiveRows\\.only\\(table\\))\\.progress\\(\\)|TranslationTable::progress\\b"
                    + "|\\.row\\((?!\\))");

    /**
     * The first line of a method, capturing its name.
     */
    private static final Pattern METHOD = Pattern.compile(
            "^ {4}(?: {4})?(?=[\\w<])(?!return |throw |new |else )[\\w<>\\[\\].,? ]* (\\w+)\\((?:@|final |\\)).*");

    /**
     * The words that look like a method's name at the start of a block.
     */
    private static final Set<String> BLOCKS = Set.of("if", "for", "while", "switch", "catch", "try", "synchronized");

    /**
     * The methods that read every row, with the reason each must.
     */
    private static final Map<String, String> ON_PURPOSE = Map.ofEntries(
            Map.entry("action/OwnedTextAction.java#add",
                    "stores every row again beside the new ones"),
            Map.entry("action/OwnedTextAction.java#held",
                    "a text is written into its row even while the row is aside, and never gets a second one"),
            Map.entry("action/OwnedTextAction.java#keysHeld",
                    "a new key avoids the key of a row in a table the person does not see, and never says so"),
            Map.entry("action/OwnedTextAction.java#newRows",
                    "a key once given is never given again"),
            Map.entry("action/OwnedTextAction.java#mark",
                    "sets rows aside and takes them back"),
            Map.entry("action/OwnedTextAction.java#requireNoOther",
                    "a row aside in a table out of reach still keeps its slot from getting a second one"),
            Map.entry("action/PastedTexts.java#into",
                    "a line taken out by cutting it still has the translations it is pasted with"),
            Map.entry("agent/tool/AddStringsTool.java#check",
                    "refuses a key that a row aside keeps"),
            Map.entry("agent/tool/AddStringsTool.java#call",
                    "keys are unique among all rows"),
            Map.entry("agent/tool/DocumentTextsReadTool.java#call",
                    "lists a trashed document's rows, marked as trashed, and skips only rows whose slot is gone"),
            Map.entry("agent/tool/FindStringsTool.java#call",
                    "pages by the position among all rows, and skips the rows aside itself"),
            Map.entry("agent/tool/FindStringsTool.java#resume",
                    "pages by the position among all rows"),
            Map.entry("agent/tool/Tables.java#notFound",
                    "says that a string is not found because its document is in the trash"),
            Map.entry("format/CsvFormat.java#apply",
                    "a file brought in keeps the rows it does not name"),
            Map.entry("table/owned/OwnedRowFollower.java#copy",
                    "stores every row again beside the copies"),
            Map.entry("table/owned/OwnedRowVisibility.java#governedBy",
                    "the rights on a row aside are still its owner's"),
            Map.entry("table/owned/OwnedRowVisibility.java#kept",
                    "a write keeps the rows its writer does not see"),
            Map.entry("table/owned/OwnedRowVisibility.java#shown",
                    "decides who sees a row, not whether it is in use"),
            Map.entry("table/owned/OwnedRows.java#addedBy",
                    "the rights on a row being added are its owner's"),
            Map.entry("table/owned/OwnedRows.java#find",
                    "an owner finds its row aside instead of getting a second one"),
            Map.entry("table/owned/OwnedRows.java#follow",
                    "sets rows aside and takes them back"),
            Map.entry("table/owned/OwnedRows.java#governedBy",
                    "the rights on a row aside are still its owner's"),
            Map.entry("table/owned/OwnedRows.java#holdsRowsOf",
                    "a table keeps the rows of its module while they are aside"),
            Map.entry("table/owned/OwnedRows.java#refusal",
                    "guards every row against a write that would lose it"),
            Map.entry("table/owned/OwnedRows.java#twice",
                    "an owner never gets a second row, not even beside one aside"),
            Map.entry("table/owned/OwnedTextFollower.java#follow",
                    "sets rows aside and takes them back"),
            Map.entry("table/owned/OwnedRows.java#uniqueKey",
                    "a key once given is never given again"),
            Map.entry("TranslationStringsService.java#find",
                    "finds the row of a key and answers only if it is in use"));

    @Test
    @DisplayName("every method that reads rows past ActiveRows is listed with its reason, and no listed one is gone")
    void listsEveryReader() throws IOException {
        final Map<String, Set<Integer>> readers = new TreeMap<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (final Path file : files.filter(path -> path.toString().endsWith(".java")).sorted().toList()) {
                final String name = SOURCES.relativize(file).toString().replace('\\', '/');
                if (!THEMSELVES.contains(name)) {
                    collect(name, Files.readAllLines(file), readers);
                }
            }
        }

        assertThat(readers.keySet())
                .as("methods that read a table's rows themselves, with their lines: %s%nRead them through ActiveRows, "
                        + "or say in ON_PURPOSE why the method must see rows that were set aside", readers)
                .containsExactlyInAnyOrderElementsOf(ON_PURPOSE.keySet());
    }

    @Test
    @DisplayName("the search finds each way to read rows, and passes a read through ActiveRows")
    void findsReads() {
        final Map<String, Set<Integer>> readers = new TreeMap<>();
        collect("A.java", List.of(
                "    static int all(@NotNull final TranslationTable table) {",
                "        for (final Entry entry : table.entries()) {",
                "    private static Optional<Entry> byKey(",
                "    Map<String, List<Entry>> byKey(@NotNull final TranslationTable table,",
                "        return table.entry(key);",
                "    void counted() {",
                "        if (done()) {",
                "            spec.progress(TranslationTable::progress);",
                "    int shown(final TranslationTable table) {",
                "        return ActiveRows.of(table).size() + Tables.entry(table, id).size() + row.entry().size();",
                "        // table.entries() in a comment"), readers);

        assertThat(readers).containsExactlyInAnyOrderEntriesOf(Map.of("A.java#all", Set.of(2),
                "A.java#byKey", Set.of(5), "A.java#counted", Set.of(8)));
    }

    /**
     * Collects the reads of one file by the method they are in.
     *
     * @param name    the file's name
     * @param lines   its lines
     * @param readers receives the line numbers by {@code file#method}
     */
    private static void collect(@NotNull final String name,
                                @NotNull final List<String> lines,
                                @NotNull final Map<String, Set<Integer>> readers) {
        String method = "";
        for (int index = 0; index < lines.size(); index++) {
            final String line = lines.get(index);
            final String code = line.strip();
            if (code.startsWith("*") || code.startsWith("/*") || code.startsWith("//")) {
                continue;
            }
            final Matcher declared = METHOD.matcher(line);
            if (declared.matches() && !BLOCKS.contains(declared.group(1))) {
                method = declared.group(1);
            }
            if (READ.matcher(line).find()) {
                readers.computeIfAbsent(name + "#" + method, key -> new TreeSet<>()).add(index + 1);
            }
        }
    }
}
