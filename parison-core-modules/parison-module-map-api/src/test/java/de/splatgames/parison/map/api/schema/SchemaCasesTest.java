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

package de.splatgames.parison.map.api.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.property.PropertyType;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests of property schemas against the cases the browser's schema model is tested against too: the JSON form of a
 * schema with every value type, the problem each checked text gives, the Tiled type each field writes, and the schemas
 * of a project's classes.
 *
 * <p>The cases are the shared truth: a problem code, a JSON key or a Tiled type that differs here differs between the
 * server's checks and the inspector's.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SchemaCasesTest {

    /**
     * Reads and writes JSON text.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The cases' resource.
     */
    @NotNull
    private static final String CASES = "schema-cases.json";

    /**
     * Reads the project's types in their stored form.
     */
    @NotNull
    private static final Codec<List<PropertyType>> TYPES = RecordCodecs.derive(PropertyType.class).listOf();

    @Test
    @DisplayName("the shared schema reads with every value type and writes back to the same JSON")
    void readsAndWritesTheSchema() {
        final JsonNode form = cases().get("schema");

        final PropertySchema schema = schema();

        assertThat(schema.closed()).isFalse();
        assertThat(schema.fields()).extracting(field -> field.type().jsonName()).containsExactly("text", "multiline",
                "int", "float", "float", "bool", "color", "enum", "enum", "enum", "enum", "vector", "list", "class",
                "file", "object", "location", "map", "reference");
        assertThat(reparse(PropertySchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, schema).result().orElseThrow()))
                .isEqualTo(form);
    }

    @NotNull
    @TestFactory
    @DisplayName("every checked text gives the problem the cases expect, or none")
    Stream<DynamicTest> checksTexts() {
        final PropertySchema schema = schema();
        final List<DynamicTest> tests = new ArrayList<>();
        for (final JsonNode entry : cases().get("checks")) {
            final String name = entry.get("field").stringValue();
            final String text = entry.get("text").stringValue();
            final JsonNode problem = entry.get("problem");
            tests.add(DynamicTest.dynamicTest(name + " = " + JSON.writeValueAsString(text), () -> {
                final SchemaField field = schema.field(name).orElseThrow();

                final List<SchemaProblem> found = alone(field).check(List.of(field.property(text)));

                if (problem.isNull()) {
                    assertThat(found).isEmpty();
                } else {
                    final OptionalDouble limit = problem.has("limit")
                            ? OptionalDouble.of(problem.get("limit").doubleValue()) : OptionalDouble.empty();
                    assertThat(found).extracting(SchemaProblem::field, SchemaProblem::code, SchemaProblem::limit)
                            .containsExactly(tuple(name, problem.get("code").stringValue(), limit));
                }
            }));
        }
        assertThat(tests).hasSize(34);
        return tests.stream();
    }

    @NotNull
    @TestFactory
    @DisplayName("every field writes its text with the Tiled type and project type the cases expect, and accepts it")
    Stream<DynamicTest> writesTiledForms() {
        final PropertySchema schema = schema();
        final List<DynamicTest> tests = new ArrayList<>();
        for (final JsonNode entry : cases().get("tiled")) {
            final String name = entry.get("field").stringValue();
            final String text = entry.get("text").stringValue();
            final String type = entry.get("type").stringValue();
            final Optional<String> propertyType = entry.has("propertyType")
                    ? Optional.of(entry.get("propertyType").stringValue()) : Optional.empty();
            tests.add(DynamicTest.dynamicTest(name + " as " + type + " " + JSON.writeValueAsString(text), () -> {
                final SchemaField field = schema.field(name).orElseThrow();

                final Property property = field.property(text);

                assertThat(field.tiledType()).isEqualTo(type);
                assertThat(property.name()).isEqualTo(name);
                assertThat(property.type()).isEqualTo(type);
                assertThat(property.propertyType()).isEqualTo(propertyType);
                assertThat(property.value()).isEqualTo(text);
                assertThat(alone(field).check(List.of(property))).isEmpty();
            }));
        }
        assertThat(tests).hasSize(17);
        return tests.stream();
    }

    @Test
    @DisplayName("a class of the project's types is the schema the cases expect, with nested classes and enums")
    void convertsProjectClasses() {
        final ProjectTypes types = types();
        final JsonNode classes = cases().get("classes");

        assertThat(classes.propertyNames()).containsExactly("Spawn", "Point", "Loop");
        for (final Map.Entry<String, JsonNode> entry : classes.properties()) {
            final PropertySchema expected = PropertySchema.CODEC.parse(JsonNodeOps.INSTANCE, entry.getValue()).result()
                    .orElseThrow();

            assertThat(PropertySchema.of(types, entry.getKey())).as(entry.getKey()).contains(expected);
        }
    }

    @Test
    @DisplayName("an enum or an unknown name of the project's types is no class")
    void findsOnlyClasses() {
        final ProjectTypes types = types();

        assertThat(PropertySchema.of(types, "Direction")).isEmpty();
        assertThat(PropertySchema.of(types, "Nowhere")).isEmpty();
    }

    /**
     * Reads the cases.
     *
     * @return their JSON
     */
    @NotNull
    private static JsonNode cases() {
        try (InputStream input = Objects.requireNonNull(SchemaCasesTest.class.getResourceAsStream(CASES), CASES)) {
            return JSON.readTree(input);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads the cases' schema.
     *
     * @return the schema
     */
    @NotNull
    private static PropertySchema schema() {
        return PropertySchema.CODEC.parse(JsonNodeOps.INSTANCE, cases().get("schema")).result().orElseThrow();
    }

    /**
     * Returns a schema of one field, so a case checks its field and no other field of the shared schema, whose
     * required fields would report themselves as missing.
     *
     * @param field the field
     * @return the schema
     */
    @NotNull
    private static PropertySchema alone(@NotNull final SchemaField field) {
        return PropertySchema.builder().field(field).build();
    }

    /**
     * Reads the cases' project types, whose types are stored as a types document stores them.
     *
     * @return the types
     */
    @NotNull
    private static ProjectTypes types() {
        final List<PropertyType> read = TYPES.parse(JsonNodeOps.INSTANCE, cases().get("types").get("types")).result()
                .orElseThrow();
        return new ProjectTypes(read, List.of(), Optional.empty(), FileForm.JSON);
    }

    /**
     * Writes and reads a node again, so numbers have the node types a parser gives them.
     *
     * @param node the node
     * @return the parsed node
     */
    @NotNull
    private static JsonNode reparse(@NotNull final JsonNode node) {
        return JSON.readTree(JSON.writeValueAsString(node));
    }
}
