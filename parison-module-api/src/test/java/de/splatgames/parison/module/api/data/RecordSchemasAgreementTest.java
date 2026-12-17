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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.fixture.Seeds;
import java.util.Random;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;

/**
 * Checks, for random JSON values near every record shape of the {@link SchemaZoo}, that the derived JSON Schema
 * accepts exactly the values the derived codec decodes, and that everything the codec encodes is valid.
 *
 * <p>The schema is judged by {@link MiniSchemaValidator}, a validator written from the specification, so the test
 * does not trust the derivation to judge itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordSchemasAgreementTest {

    /**
     * The values tried per seed and type.
     */
    private static final int VALUES = 400;

    /**
     * Returns every seed with every type of the zoo.
     *
     * @return the arguments
     */
    @NotNull
    static Stream<Arguments> runs() {
        return Seeds.of(3, 11L, 29L, 4_711L, 90_210L, 1_234_567L, 77L, 31_337L, 8_675_309L).boxed()
                .flatMap(seed -> SchemaZoo.ENTRIES.stream().map(entry -> Arguments.of(seed, entry)));
    }

    @ParameterizedTest(name = "seed {0}, {1}")
    @MethodSource("runs")
    @DisplayName("the schema accepts exactly what the codec decodes, and the codec writes only what the schema accepts")
    void schemaAndCodecAgree(final long seed, @NotNull final SchemaZoo.Entry entry) {
        final JsonCandidates candidates = new JsonCandidates(new Random(seed), entry.schema());
        int accepted = 0;
        for (int index = 0; index < VALUES; index++) {
            final JsonNode value = candidates.next();
            final boolean valid = MiniSchemaValidator.accepts(entry.schema(), value);
            final DataResult<? extends Record> decoded = entry.codec().parse(JsonNodeOps.INSTANCE, value);

            assertThat(decoded.isSuccess())
                    .as("seed %d, %s, value %s: schema says %s, codec says %s", seed, entry, value, valid,
                            decoded.error().orElse("decoded"))
                    .isEqualTo(valid);
            if (valid) {
                accepted++;
                assertRoundTrip(entry, decoded.result().orElseThrow(), seed);
            }
        }
        assertThat(accepted).as("seed %d, %s: share of valid values", seed, entry)
                .isBetween(VALUES / 20, VALUES - VALUES / 20);
    }

    /**
     * Encodes a decoded value and checks that the schema accepts the result and the codec reads it back.
     *
     * @param <R>   the record type
     * @param entry the type
     * @param value the decoded value
     * @param seed  the seed, for the message
     */
    @SuppressWarnings("unchecked")
    private static <R extends Record> void assertRoundTrip(@NotNull final SchemaZoo.Entry entry,
                                                           @NotNull final Record value, final long seed) {
        final Codec<R> codec = (Codec<R>) entry.codec();
        final JsonNode encoded = codec.encodeStart(JsonNodeOps.INSTANCE, (R) value)
                .getOrThrow(message -> new AssertionError("seed " + seed + ": " + message));

        assertThat(MiniSchemaValidator.accepts(entry.schema(), encoded))
                .as("seed %d, %s: the schema accepts the encoded %s", seed, entry, encoded)
                .isTrue();
        assertThat(codec.parse(JsonNodeOps.INSTANCE, encoded).result()).hasValue((R) value);
    }
}
