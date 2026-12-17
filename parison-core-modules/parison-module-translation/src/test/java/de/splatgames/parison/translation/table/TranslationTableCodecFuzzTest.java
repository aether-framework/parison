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

package de.splatgames.parison.translation.table;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.translation.TranslationData;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Fuzzes decoding stored tables and migrating version 1 tables.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationTableCodecFuzzTest {

    /**
     * Reads the fuzzed JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @FuzzTest(maxDuration = "1m")
    void decodingNeverThrowsAndADecodedTableEncodesToWhatDecodesToItself(@NotNull final byte[] data) {
        final JsonNode stored;
        try {
            stored = MAPPER.readTree(new String(data, StandardCharsets.UTF_8));
        } catch (final JacksonException exception) {
            return;
        }
        if (stored == null) {
            return;
        }

        for (final JsonNode input : new JsonNode[] {stored, migrate(stored)}) {
            final DataResult<TranslationTable> decoded = TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, input);
            if (decoded.isError()) {
                continue;
            }
            final TranslationTable table = decoded.result().orElseThrow();
            final JsonNode encoded = TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table)
                    .getOrThrow(AssertionError::new);

            assertThat(TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).hasValue(table);
            assertThat(table.progress()).hasSize(table.locales().size() - 1);
        }
    }

    /**
     * Runs the fix from version 1 to 2 on a copy of the input.
     *
     * @param stored the input
     * @return the migrated input
     */
    @NotNull
    private static JsonNode migrate(@NotNull final JsonNode stored) {
        return TranslationData.migrate(new Dynamic<>(JsonNodeOps.INSTANCE, stored.deepCopy())).value();
    }
}
