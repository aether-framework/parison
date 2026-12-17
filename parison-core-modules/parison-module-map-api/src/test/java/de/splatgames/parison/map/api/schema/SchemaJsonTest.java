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

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests of the JSON form of {@link PropertySchema}, against the schema of every value type in the shared cases
 * ({@code written} in {@code schema-cases.json}), which the browser's mirror reads too.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SchemaJsonTest {

    /**
     * Reads and writes JSON text.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The resource of the shared cases.
     */
    @NotNull
    private static final String FIXTURE = "schema-cases.json";

    @Test
    @DisplayName("a schema of every value type is written exactly as the shared fixture")
    void writesTheFixture() throws IOException {
        final JsonNode written = reparse(PropertySchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, everyType(true))
                .result().orElseThrow());

        assertThat(written).isEqualTo(fixture());
    }

    @Test
    @DisplayName("the shared fixture reads back as the schema, without the codec, which is code")
    void readsTheFixture() throws IOException {
        final DataResult<PropertySchema> read = PropertySchema.CODEC.parse(JsonNodeOps.INSTANCE, fixture());

        assertThat(read.result()).contains(everyType(false));
        assertThat(read.result().orElseThrow().field("gradient").orElseThrow().codec()).isEmpty();
    }

    @Test
    @DisplayName("only the keys a field needs are written")
    void writesOnlyWhatAFieldNeeds() throws IOException {
        final PropertySchema schema = PropertySchema.builder().text("name").build();

        assertThat(JSON.writeValueAsString(PropertySchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, schema).result()
                .orElseThrow())).isEqualTo("{\"closed\":false,\"fields\":[{\"name\":\"name\",\"type\":\"text\"}]}");
    }

    @Test
    @DisplayName("an unknown type, a field without a name or a broken localized text is an error naming the place")
    void refusesMalformedForms() throws IOException {
        assertThat(error("{\"fields\":[{\"name\":\"a\",\"type\":\"matrix\"}]}"))
                .contains("schema.fields[0].type").contains("matrix");
        assertThat(error("{\"fields\":[{\"type\":\"text\"}]}")).contains("schema.fields[0]");
        assertThat(error("{\"fields\":[{\"name\":\"a\",\"type\":\"text\",\"label\":{\"de\":\"x\"}}]}"))
                .contains("schema.fields[0].label");
        assertThat(error("{\"fields\":[{\"name\":\"a\",\"type\":\"enum\"}]}")).contains("at least one value");
        assertThat(error("[]")).contains("schema");
        assertThat(error("{\"fields\":{}}")).contains("schema.fields");
    }

    @Test
    @DisplayName("keys a newer form adds are ignored when read")
    void ignoresUnknownKeys() throws IOException {
        final DataResult<PropertySchema> read = PropertySchema.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(
                "{\"closed\":false,\"fields\":[{\"name\":\"a\",\"type\":\"text\",\"hint\":\"x\"}],\"group\":1}"));

        assertThat(read.result()).contains(PropertySchema.builder().text("a").build());
    }

    @Test
    @DisplayName("a localized text is written with en first and its translations")
    void writesLocalizedTexts() {
        assertThat(SchemaJson.text(LocalizedText.of("Facing", Map.of("ja", "向き", "de", "Blickrichtung")))
                .toString()).isEqualTo("{\"en\":\"Facing\",\"de\":\"Blickrichtung\",\"ja\":\"向き\"}");
    }

    /**
     * Returns the schema the fixture holds.
     *
     * @param withCodec whether the field {@code gradient} has its codec
     * @return the schema
     */
    @NotNull
    static PropertySchema everyType(final boolean withCodec) {
        final PropertySchema.Builder builder = PropertySchema.builder()
                .text("title").label(LocalizedText.of("Title", Map.of("de", "Titel", "ja", "タイトル"))).required()
                .pattern("[A-Za-z ]+").maxLength(32)
                .multiline("notes").description(LocalizedText.of("Notes for the team"))
                .integer("count").defaultValue(3).range(0, 10).step(1)
                .number("radius").unit(Unit.PIXELS).range(0, 1024).step(0.5)
                .bool("hidden").defaultValue(false)
                .color("tint")
                .enumeration("face", "down", "up", "left", "right").defaultValue("down").propertyType("Facing")
                .flags("seasons", "spring", "summer", "fall", "winter").storage(EnumStorage.INT)
                .vector("offset", 3).unit(Unit.PIXELS)
                .list("tags", SchemaField.builder("", ValueType.TEXT).maxLength(16).build())
                .structure("light", PropertySchema.builder().number("intensity").defaultValue(1).range(0, 4).build())
                .propertyType("Light")
                .file("sprite")
                .object("target").kinds("acme.npc:npc-spot")
                .location("home").kinds("acme.npc:npc-spot")
                .map("destination")
                .reference("item", ReferenceKind.of(ModuleId.of("acme.items"), "item", LocalizedText.of("Item")))
                .text("gradient");
        if (withCodec) {
            builder.codec(ValueCodec.of("acme.lights:gradient", text -> Optional.empty()));
        }
        return builder.closed().build();
    }

    /**
     * Reads the schema of every value type from the shared cases.
     *
     * @return its JSON
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static JsonNode fixture() throws IOException {
        try (InputStream input = Objects.requireNonNull(SchemaJsonTest.class.getResourceAsStream(FIXTURE),
                FIXTURE)) {
            return JSON.readTree(input).required("written");
        }
    }

    /**
     * Writes and reads a node again, so numbers have the node types a parser gives them.
     *
     * @param node the node
     * @return the parsed node
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static JsonNode reparse(@NotNull final JsonNode node) throws IOException {
        return JSON.readTree(JSON.writeValueAsString(node));
    }

    /**
     * Reads a malformed form.
     *
     * @param text the JSON text
     * @return the error message
     * @throws IOException if the text is no JSON
     */
    @NotNull
    private static String error(@NotNull final String text) throws IOException {
        return PropertySchema.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(text)).error().orElseThrow();
    }
}
