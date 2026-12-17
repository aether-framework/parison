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
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;

/**
 * Fuzzes reading files from elsewhere into new tables, as an import of a directory layout does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ImportFuzzTest {

    /**
     * The largest input one invocation looks at.
     */
    private static final int MAX_BYTES = 65_536;

    @FuzzTest(maxDuration = "1m")
    void readingYamlNeverThrowsAndAReadTableRoundTrips(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final YamlFormat format = new YamlFormat();
        final FileSet files = FileSet.builder().add("en.yaml", bounded).add("de.yaml", bounded).build();

        final DataResult<TranslationTable> read = format.readNew(files, TranslationTable.empty());
        if (read.isError()) {
            assertThat(read.error().orElseThrow()).isNotBlank();
            return;
        }

        final TranslationTable table = read.result().orElseThrow();
        assertThat(table.locales()).containsExactly("de", "en");
        assertThat(format.read(format.write(table), table).result()).hasValue(table);
    }

    @FuzzTest(maxDuration = "1m")
    void readingNewCsvNeverThrowsAndAReadTableRoundTrips(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final CsvFormat format = new CsvFormat();

        final DataResult<TranslationTable> read = format.readNew(FileSet.builder().add(CsvFormat.FILE, bounded)
                .build(), TranslationTable.empty());
        if (read.isError()) {
            assertThat(read.error().orElseThrow()).contains("translations.csv");
            return;
        }

        final TranslationTable table = read.result().orElseThrow();
        assertThat(format.read(format.write(table), table).result()).hasValue(table);
    }
}
