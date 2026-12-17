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

package de.splatgames.parison.map.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.map.api.form.KeptText;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests of the hand-written codecs of {@link Property} and {@link MapObject}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodecsTest {

    /**
     * Reads and writes JSON text.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @DisplayName("a property leaves out every default and decodes back the same")
    void property() {
        final Property plain = Property.string("name", "Bram");
        final Property typed = Property.of("seed", "int", "7");

        assertThat(encode(Property.CODEC.encodeStart(JsonNodeOps.INSTANCE, plain)))
                .isEqualTo("{\"name\":\"name\",\"value\":\"Bram\"}");
        assertThat(encode(Property.CODEC.encodeStart(JsonNodeOps.INSTANCE, typed)))
                .isEqualTo("{\"name\":\"seed\",\"type\":\"int\",\"value\":\"7\"}");
        assertThat(decodeProperty("{\"name\":\"name\",\"value\":\"Bram\"}")).isEqualTo(plain);
        assertThat(decodeProperty("{\"name\":\"empty\"}")).isEqualTo(Property.string("empty", ""));
    }

    @Test
    @DisplayName("a property with members, items, references and a form decodes back the same")
    void richProperty() {
        final AssetRef file = AssetRef.of(UUID.fromString("019a0000-0000-7000-8000-000000000001"));
        final Property property = new Property("spawn", "class", Optional.of("Spawn"), "",
                List.of(Property.of("count", "int", "3")), List.of(Property.of("", "bool", "true")),
                Optional.of(file), Optional.of(DocumentRef.of("doc-1")), Optional.empty(),
                Optional.of(new SourceForm(List.of("type", "name"), List.of(new KeptText("value", "07", "7")),
                        List.of(), List.of(), List.of(), Optional.empty())));

        final JsonNode encoded = Property.CODEC.encodeStart(JsonNodeOps.INSTANCE, property).result().orElseThrow();

        assertThat(Property.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(property);
        assertThat(References.find(Property.CODEC, encoded).result().orElseThrow())
                .extracting(found -> found.kind()).containsExactlyInAnyOrder(ReferenceKind.ASSET.id(),
                        ReferenceKind.DOCUMENT.id());
    }

    @Test
    @DisplayName("an object property keeps its target's stable id beside the Tiled id, and leaves it out when unknown")
    void objectProperty() {
        final Property door = Property.pointingAt("door", "019a0000-0000-7000-8000-0000000000d1", 7);

        assertThat(encode(Property.CODEC.encodeStart(JsonNodeOps.INSTANCE, door))).isEqualTo(
                "{\"name\":\"door\",\"type\":\"object\",\"value\":\"7\","
                        + "\"object\":\"019a0000-0000-7000-8000-0000000000d1\"}");
        assertThat(decodeProperty("{\"name\":\"door\",\"type\":\"object\",\"value\":\"7\","
                + "\"object\":\"019a0000-0000-7000-8000-0000000000d1\"}")).isEqualTo(door);
        assertThat(decodeProperty("{\"name\":\"door\",\"type\":\"object\",\"value\":\"7\"}").object()).isEmpty();
        assertThat(door.withObject(Optional.empty())).isEqualTo(Property.of("door", Property.OBJECT, "7"));
        assertThat(door.withValue("9").object()).contains("019a0000-0000-7000-8000-0000000000d1");
        assertThat(Property.of("spawn", "class", "").withNested(List.of(door), List.of()).members())
                .containsExactly(door);
    }

    @Test
    @DisplayName("an object property refuses an empty target and a negative Tiled id")
    void objectPropertyRefusals() {
        assertThatThrownBy(() -> Property.pointingAt("door", "", 7)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Property.pointingAt("door", "x", -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Property.pointingAt("door", null, 1)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a property without a name or with an empty type is refused")
    void refusesBrokenProperties() {
        assertThat(Property.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree("{\"value\":\"x\"}")).error())
                .hasValueSatisfying(error -> assertThat(error).contains("Property.name"));
        assertThat(Property.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree("{\"name\":\"a\",\"type\":\"\"}"))
                .isError()).isTrue();
        assertThat(Property.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree("[]")).isError()).isTrue();
    }

    @Test
    @DisplayName("a property reads its value as a number or a boolean where it is one")
    void typedReads() {
        assertThat(Property.of("a", "int", " 42 ").asLong()).hasValue(42);
        assertThat(Property.of("a", "float", "0.30").asDouble()).hasValue(0.3);
        assertThat(Property.of("a", "float", "NaN").asDouble()).isEmpty();
        assertThat(Property.of("a", "bool", "true").asBoolean()).contains(Boolean.TRUE);
        assertThat(Property.of("a", "bool", "yes").asBoolean()).isEmpty();
        assertThat(Property.of("a", "int", "x").asLong()).isEmpty();
        assertThat(Property.string("a", "1").withValue("2").value()).isEqualTo("2");
    }

    @Test
    @DisplayName("an object leaves out every default, writes points flat, and decodes back the same")
    void object() {
        final MapObject rectangle = MapObject.rectangle(7, "00003", 32.0, 48.0, 16.0, 8.0);
        final MapObject polygon = new MapObject(1.5, 2.0, 9, "00004", "zone", "forage_area", ObjectShape.POLYGON, 0.0,
                0.0, 0.0, 0L, false, 0.5, Optional.empty(), List.of(new Point(0, 0), new Point(16, -8)),
                Optional.empty(), List.of(Property.string("item", "rock")), Optional.empty());

        assertThat(encode(MapObject.CODEC.encodeStart(JsonNodeOps.INSTANCE, rectangle))).isEqualTo(
                "{\"x\":32.0,\"y\":48.0,\"tmxId\":7,\"order\":\"00003\",\"width\":16.0,\"height\":8.0}");
        assertThat(encode(MapObject.CODEC.encodeStart(JsonNodeOps.INSTANCE, polygon))).isEqualTo(
                "{\"x\":1.5,\"y\":2.0,\"tmxId\":9,\"order\":\"00004\",\"name\":\"zone\",\"type\":\"forage_area\","
                        + "\"shape\":\"polygon\",\"visible\":false,\"opacity\":0.5,\"points\":[0.0,0.0,16.0,-8.0],"
                        + "\"properties\":[{\"name\":\"item\",\"value\":\"rock\"}]}");
        assertThat(MapObject.CODEC.parse(JsonNodeOps.INSTANCE, MapObject.CODEC.encodeStart(JsonNodeOps.INSTANCE,
                polygon).result().orElseThrow()).result()).contains(polygon);
    }

    @Test
    @DisplayName("an object with an odd count of point numbers, an unknown shape or a gid above 32 bits is refused")
    void refusesBrokenObjects() {
        assertThat(decodeObject("{\"x\":0,\"y\":0,\"order\":\"0\",\"points\":[1]}").isError()).isTrue();
        assertThat(decodeObject("{\"x\":0,\"y\":0,\"order\":\"0\",\"shape\":\"star\"}").isError()).isTrue();
        assertThat(decodeObject("{\"x\":0,\"y\":0,\"order\":\"0\",\"gid\":4294967296}").isError()).isTrue();
        assertThat(decodeObject("{\"x\":0,\"y\":0,\"order\":\"0\",\"opacity\":2}").isError()).isTrue();
        assertThat(decodeObject("{\"y\":0,\"order\":\"0\"}").error())
                .hasValueSatisfying(error -> assertThat(error).contains("MapObject.x"));
        assertThat(decodeObject("{\"x\":0,\"y\":0,\"order\":\"0\",\"gid\":3221225474}").result().orElseThrow()
                .isTile()).isTrue();
    }

    /**
     * Writes an encoding as compact JSON text.
     *
     * @param result the encoding
     * @return the text
     */
    @NotNull
    private static String encode(@NotNull final DataResult<JsonNode> result) {
        return result.result().orElseThrow().toString();
    }

    /**
     * Decodes a property from JSON text.
     *
     * @param json the text
     * @return the property
     */
    @NotNull
    private static Property decodeProperty(@NotNull final String json) {
        return Property.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(json)).result().orElseThrow();
    }

    /**
     * Decodes an object from JSON text.
     *
     * @param json the text
     * @return the result
     */
    @NotNull
    private static DataResult<MapObject> decodeObject(@NotNull final String json) {
        return MapObject.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(json));
    }
}
