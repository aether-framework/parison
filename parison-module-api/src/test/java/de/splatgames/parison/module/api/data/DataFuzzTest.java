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
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import java.lang.invoke.MethodHandles;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Fuzzes the conversion of arbitrary JSON trees and the decoding of arbitrary JSON into derived records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DataFuzzTest {

    /**
     * The largest input one invocation looks at.
     */
    private static final int MAX_BYTES = 65_536;

    /**
     * Parses the fuzzer's bytes.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A record with every kind of component the derivation supports.
     *
     * @param name     a string
     * @param count    an int
     * @param ratio    a double
     * @param enabled  a boolean
     * @param tags     a list
     * @param values   a map
     * @param label    an optional
     * @param children the record itself, nested
     */
    private record Sample(@NotNull String name, int count, double ratio, boolean enabled, @NotNull List<String> tags,
                          @NotNull Map<String, Long> values, @NotNull Optional<String> label,
                          @NotNull List<Sample> children) {
    }

    /**
     * The derived codec of {@link Sample}.
     */
    private static final Codec<Sample> SAMPLE = RecordCodecs.derive(MethodHandles.lookup(), Sample.class);

    @FuzzTest(maxDuration = "2m")
    void convertingAParsedTreeReproducesIt(@NotNull final byte[] data) {
        final JsonNode tree = parse(data);
        if (tree == null) {
            return;
        }

        final JsonNode converted = JsonNodeOps.INSTANCE.convertTo(new JsonNodeOps(JsonNodeFactory.instance), tree);

        assertThat(converted).isEqualTo(tree);
    }

    @FuzzTest(maxDuration = "2m")
    void decodingNeverThrowsAndADecodedRecordRoundTrips(@NotNull final byte[] data) {
        final JsonNode tree = parse(data);
        if (tree == null) {
            return;
        }

        final DataResult<Sample> decoded = SAMPLE.parse(JsonNodeOps.INSTANCE, tree);
        if (decoded.isError()) {
            assertThat(decoded.error()).isPresent();
            return;
        }

        final Sample sample = decoded.result().orElseThrow();
        final JsonNode encoded = SAMPLE.encodeStart(JsonNodeOps.INSTANCE, sample).getOrThrow(AssertionError::new);
        assertThat(SAMPLE.parse(JsonNodeOps.INSTANCE, encoded).result()).hasValue(sample);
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
