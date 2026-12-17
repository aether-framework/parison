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

package de.splatgames.parison.module.api.data;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Fuzzes the agreement of derived schemas and codecs: for arbitrary JSON, every record type of the
 * {@link SchemaZoo} has a schema that accepts the value exactly when its codec decodes it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordSchemasFuzzTest {

    /**
     * The largest input one invocation looks at.
     */
    private static final int MAX_BYTES = 16_384;

    /**
     * Parses the fuzzer's bytes.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @FuzzTest(maxDuration = "1m")
    void schemaAcceptsExactlyWhatTheCodecDecodes(@NotNull final byte[] data) {
        final JsonNode tree = parse(data);
        if (tree == null) {
            return;
        }
        for (final SchemaZoo.Entry entry : SchemaZoo.ENTRIES) {
            final boolean valid = MiniSchemaValidator.accepts(entry.schema(), tree);

            assertThat(entry.codec().parse(JsonNodeOps.INSTANCE, tree).isSuccess())
                    .as("%s, value %s", entry, tree)
                    .isEqualTo(valid);
        }
    }

    /**
     * Parses the fuzzer's bytes as JSON, bounded in size.
     *
     * @param data the fuzzer's bytes
     * @return the tree, or {@code null} if the bytes are not JSON or an empty document
     */
    @Nullable
    private static JsonNode parse(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        try {
            final JsonNode tree = MAPPER.readTree(new String(bounded, StandardCharsets.UTF_8));
            return tree.isMissingNode() ? null : tree;
        } catch (final JacksonException exception) {
            return null;
        }
    }
}
