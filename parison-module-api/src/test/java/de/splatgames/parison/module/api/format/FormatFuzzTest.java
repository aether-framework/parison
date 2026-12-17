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

package de.splatgames.parison.module.api.format;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.format.text.CsvTable;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Fuzzes the CSV reader with arbitrary text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatFuzzTest {

    /**
     * The largest input one invocation looks at.
     */
    private static final int MAX_BYTES = 65_536;

    @FuzzTest(maxDuration = "2m")
    void csvReadingNeverThrowsAndWritingWhatWasReadReadsTheSame(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final String text = new String(bounded, StandardCharsets.UTF_8);

        final DataResult<List<List<String>>> parsed = CsvTable.parse(text);
        if (parsed.isError()) {
            assertThat(parsed.error().orElseThrow()).startsWith("Line ");
            return;
        }

        final List<List<String>> rows = parsed.result().orElseThrow();
        assertThat(CsvTable.parse(CsvTable.write(rows)).result()).hasValue(rows);
    }
}
