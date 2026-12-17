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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Fuzzes reading translator files back into a table, with and without the state of its texts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CsvFormatFuzzTest {

    /**
     * The largest input one invocation looks at.
     */
    private static final int MAX_BYTES = 65_536;

    /**
     * The format under test.
     */
    private static final CsvFormat FORMAT = new CsvFormat();

    @FuzzTest(maxDuration = "2m")
    void readingNeverThrowsAndAReadTableWritesAndReadsTheSame(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final FileSet files = FileSet.builder().add(CsvFormat.FILE, bounded).build();

        for (final TranslationTable base : List.of(Fixtures.table(), Fixtures.stateful())) {
            final DataResult<TranslationTable> read = FORMAT.read(files, base);
            if (read.isError()) {
                assertThat(read.error().orElseThrow()).contains("translations.csv");
                continue;
            }

            final TranslationTable table = read.result().orElseThrow();
            assertThat(FORMAT.read(FORMAT.write(table), table).result()).hasValue(table);
            assertUnchangedCellsKeepTheirState(base, table);
        }
    }

    /**
     * Checks that reading a file kept the state of every text whose cell did not change, in every entry whose source
     * text did not change either: a file changes the state of a text only by changing the text or its source. A row
     * may also remove a text or add one, which the check leaves to the round trip.
     *
     * @param base the table the file was read into
     * @param read the table after reading
     */
    private static void assertUnchangedCellsKeepTheirState(@NotNull final TranslationTable base,
                                                           @NotNull final TranslationTable read) {
        for (final TranslationTable.Entry before : base.entries()) {
            final TranslationTable.Entry after = read.entry(before.key()).orElseThrow();
            assertThat(after.id()).isEqualTo(before.id());
            if (!sourceText(before, base).equals(sourceText(after, read))) {
                continue;
            }
            for (final Map.Entry<String, TranslationTable.Text> text : before.texts().entrySet()) {
                final TranslationTable.Text now = after.texts().get(text.getKey());
                if (now != null && now.text().equals(text.getValue().text())) {
                    assertThat(now).as("%s %s", before.key(), text.getKey()).isEqualTo(text.getValue());
                }
            }
            // An edited translation may stop referring to an earlier source, but no earlier source appears.
            assertThat(before.earlierSources()).containsAllEntriesOf(after.earlierSources());
        }
    }

    /**
     * Returns the source text of an entry.
     *
     * @param entry the entry
     * @param table the table it is in
     * @return the source text, or the empty text if it has none
     */
    @NotNull
    private static String sourceText(@NotNull final TranslationTable.Entry entry,
                                     @NotNull final TranslationTable table) {
        final TranslationTable.Text source = entry.texts().get(table.sourceLocale());
        return source == null ? "" : source.text();
    }
}
