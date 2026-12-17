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

package de.splatgames.parison.module.api.field;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the shared field cases, which the browser's model reads as well, so both sides read, write and check field
 * schemas alike.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FieldCasesTest {

    /**
     * Reads and writes JSON text.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @DisplayName("the shared schema reads with every field type and writes exactly the written form")
    void readsAndWritesTheSchema() {
        final FieldSchema schema = schema();
        final JsonNode written = FieldSchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, schema).result().orElseThrow();
        assertThat(JSON.writeValueAsString(written)).isEqualTo(JSON.writeValueAsString(cases().get("written")));
        assertThat(FieldSchema.CODEC.parse(JsonNodeOps.INSTANCE, written).result()).contains(schema);
        assertThat(schema.presetProblems()).containsExactly(
                "The field luck names the preset missing, which the schema lacks");
    }

    /**
     * Checks every case's values against the shared schema.
     *
     * @return one test per case
     */
    @NotNull
    @TestFactory
    @DisplayName("every case's values give exactly the violations listed, by path and code")
    Stream<DynamicTest> checksTheCases() {
        final FieldSchema schema = schema();
        final List<DynamicTest> tests = new ArrayList<>();
        for (final JsonNode entry : cases().get("checks")) {
            tests.add(DynamicTest.dynamicTest(entry.get("about").stringValue(), () -> {
                final JsonNode values = entry.get("values");
                final JsonNode before = values.deepCopy();
                final List<String> expected = new ArrayList<>();
                for (final JsonNode violation : entry.get("violations")) {
                    expected.add(violation.get("path").stringValue() + " " + violation.get("code").stringValue());
                }
                final List<String> actual = FieldValues.check(schema, values).stream()
                        .map(violation -> violation.path() + " " + violation.code()).toList();
                assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);
                assertThat(values).isEqualTo(before);
            }));
        }
        return tests.stream();
    }

    /**
     * Reads every refused schema.
     *
     * @return one test per refused schema
     */
    @NotNull
    @TestFactory
    @DisplayName("every refused schema fails to read with a message")
    Stream<DynamicTest> refusesTheBrokenSchemas() {
        final List<DynamicTest> tests = new ArrayList<>();
        for (final JsonNode entry : cases().get("refused")) {
            tests.add(DynamicTest.dynamicTest(entry.get("about").stringValue(), () -> {
                final var result = FieldSchema.CODEC.parse(JsonNodeOps.INSTANCE, entry.get("schema"));
                assertThat(result.result()).isEmpty();
                assertThat(result.error()).isPresent();
            }));
        }
        return tests.stream();
    }

    /**
     * Reads the shared schema.
     *
     * @return the schema
     */
    @NotNull
    private static FieldSchema schema() {
        return FieldSchema.CODEC.parse(JsonNodeOps.INSTANCE, cases().get("schema")).result().orElseThrow();
    }

    /**
     * Reads the cases' resource.
     *
     * @return the cases
     */
    @NotNull
    private static JsonNode cases() {
        try (InputStream in = Objects.requireNonNull(FieldCasesTest.class.getResourceAsStream("field-cases.json"),
                "field-cases.json")) {
            return JSON.readTree(in);
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
