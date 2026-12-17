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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests the mapping between Aether Datafixers operations and Jackson 3 trees in {@link JsonNodeOps}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonNodeOpsTest {

    /**
     * The operations under test.
     */
    private static final JsonNodeOps OPS = JsonNodeOps.INSTANCE;

    /**
     * Parses JSON text for fixtures and expected values.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("creates scalars of the documented node types")
    void createsScalars() {
        assertThat(OPS.createString("text").toString()).isEqualTo("\"text\"");
        assertThat(OPS.createInt(7).isInt()).isTrue();
        assertThat(OPS.createLong(7L).isLong()).isTrue();
        assertThat(OPS.createFloat(1.5f).isFloat()).isTrue();
        assertThat(OPS.createDouble(1.5).isDouble()).isTrue();
        assertThat(OPS.createByte((byte) 3).isInt()).isTrue();
        assertThat(OPS.createShort((short) 3).isInt()).isTrue();
        assertThat(OPS.createBoolean(true).toString()).isEqualTo("true");
        assertThat(OPS.empty().isNull()).isTrue();
        assertThat(OPS.emptyMap().toString()).isEqualTo("{}");
        assertThat(OPS.emptyList().toString()).isEqualTo("[]");
    }

    @Test
    @DisplayName("keeps the Java type of numbers and turns unknown Number types into doubles")
    void createsNumericNodesByType() {
        assertThat(OPS.createNumeric(1).isInt()).isTrue();
        assertThat(OPS.createNumeric((short) 1).isInt()).isTrue();
        assertThat(OPS.createNumeric((byte) 1).isInt()).isTrue();
        assertThat(OPS.createNumeric(1L).isLong()).isTrue();
        assertThat(OPS.createNumeric(1.5f).isFloat()).isTrue();
        assertThat(OPS.createNumeric(1.5).isDouble()).isTrue();
        assertThat(OPS.createNumeric(new BigInteger("123456789012345678901234567890")).isBigInteger()).isTrue();
        assertThat(OPS.createNumeric(new BigDecimal("1.25")).isBigDecimal()).isTrue();
        assertThat(OPS.createNumeric(new AtomicInteger(4)).isDouble()).isTrue();
    }

    @Test
    @DisplayName("classifies nodes, and the JSON null is no kind at all")
    void classifiesNodes() throws Exception {
        final JsonNode object = MAPPER.readTree("{\"a\":1}");
        final JsonNode array = MAPPER.readTree("[1]");

        assertThat(OPS.isMap(object)).isTrue();
        assertThat(OPS.isList(array)).isTrue();
        assertThat(OPS.isString(OPS.createString("x"))).isTrue();
        assertThat(OPS.isNumber(OPS.createInt(1))).isTrue();
        assertThat(OPS.isBoolean(OPS.createBoolean(false))).isTrue();
        final JsonNode nothing = OPS.empty();
        assertThat(List.of(OPS.isMap(nothing), OPS.isList(nothing), OPS.isString(nothing), OPS.isNumber(nothing),
                OPS.isBoolean(nothing))).containsOnly(false);
    }

    @Test
    @DisplayName("reads scalar values and reports the node type, not the content, on a mismatch")
    void readsScalarsOrReportsType() {
        assertThat(OPS.getStringValue(OPS.createString("x")).result()).hasValue("x");
        assertThat(OPS.getNumberValue(OPS.createLong(5L)).result()).hasValue(5L);
        assertThat(OPS.getBooleanValue(OPS.createBoolean(true)).result()).hasValue(true);

        assertThat(OPS.getStringValue(OPS.createInt(1)).error()).hasValue("Not a string: number");
        assertThat(OPS.getNumberValue(OPS.createString("secret")).error()).hasValue("Not a number: string");
        assertThat(OPS.getBooleanValue(OPS.empty()).error()).hasValue("Not a boolean: null");
        assertThat(OPS.getList(OPS.emptyMap()).error()).hasValue("Not an array: object");
        assertThat(OPS.getMapEntries(OPS.emptyList()).error()).hasValue("Not an object: array");
    }

    @Test
    @DisplayName("builds and reads lists in order")
    void buildsAndReadsLists() {
        final JsonNode list = OPS.createList(Stream.of(OPS.createInt(1), OPS.createString("b")));

        assertThat(list.toString()).isEqualTo("[1,\"b\"]");
        assertThat(OPS.getList(list).result().orElseThrow().map(JsonNode::toString)).containsExactly("1", "\"b\"");
        assertThatThrownBy(() -> OPS.createList(Stream.of(OPS.createInt(1), null)))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("list element");
    }

    @Test
    @DisplayName("builds maps in order, a later equal key replaces the value in place, null values become null")
    void buildsMaps() {
        final JsonNode map = OPS.createMap(Stream.of(
                Pair.of(OPS.createString("b"), OPS.createInt(1)),
                Pair.of(OPS.createString("a"), null),
                Pair.of(OPS.createString("b"), OPS.createInt(2))));

        assertThat(map.toString()).isEqualTo("{\"b\":2,\"a\":null}");
    }

    @Test
    @DisplayName("turns number and boolean keys into text and rejects container and null keys")
    void convertsScalarKeys() {
        final JsonNode map = OPS.createMap(Stream.of(
                Pair.of(OPS.createInt(3), OPS.createBoolean(true)),
                Pair.of(OPS.createBoolean(false), OPS.createInt(0))));

        assertThat(map.toString()).isEqualTo("{\"3\":true,\"false\":0}");
        assertThatThrownBy(() -> OPS.createMap(Stream.of(Pair.of(OPS.emptyList(), OPS.createInt(1)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Map key must be a string, a number or a boolean, not array");
        assertThatThrownBy(() -> OPS.createMap(Stream.of(Pair.of(null, OPS.createInt(1)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Map key is null");
        assertThatThrownBy(() -> OPS.createMap(Stream.of(Pair.of(OPS.empty(), OPS.createInt(1)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Map key must be a string, a number or a boolean, not null");
    }

    @Test
    @DisplayName("reads map entries in order with string keys")
    void readsMapEntries() throws Exception {
        final JsonNode map = MAPPER.readTree("{\"z\":1,\"a\":2}");

        assertThat(OPS.getMapEntries(map).result().orElseThrow()
                .map(entry -> entry.first().toString() + "=" + entry.second()))
                .containsExactly("\"z\"=1", "\"a\"=2");
    }

    @Test
    @DisplayName("get, has, set and remove work on objects and never modify their input")
    void accessesPropertiesWithoutModifyingInput() throws Exception {
        final JsonNode original = MAPPER.readTree("{\"a\":1,\"b\":null}");

        assertThat(OPS.get(original, "a")).hasToString("1");
        assertThat(OPS.get(original, "missing")).isNull();
        assertThat(OPS.get(OPS.createInt(1), "a")).isNull();
        assertThat(OPS.has(original, "b")).isTrue();
        assertThat(OPS.has(original, "missing")).isFalse();
        assertThat(OPS.has(OPS.emptyList(), "a")).isFalse();
        assertThat(OPS.set(original, "a", OPS.createInt(9))).hasToString("{\"a\":9,\"b\":null}");
        assertThat(OPS.set(original, "c", OPS.createInt(3))).hasToString("{\"a\":1,\"b\":null,\"c\":3}");
        assertThat(OPS.set(OPS.createInt(5), "a", OPS.createInt(1))).hasToString("{\"a\":1}");
        assertThat(OPS.remove(original, "a")).hasToString("{\"b\":null}");
        final JsonNode notAnObject = OPS.createInt(5);
        assertThat(OPS.remove(notAnObject, "a")).isSameAs(notAnObject);
        assertThat(original).hasToString("{\"a\":1,\"b\":null}");
    }

    @Test
    @DisplayName("merges into lists and maps, treats null as empty and never modifies the input")
    void mergesWithoutModifyingInput() throws Exception {
        final JsonNode list = MAPPER.readTree("[1]");
        final JsonNode map = MAPPER.readTree("{\"a\":1}");
        final JsonNode other = MAPPER.readTree("{\"a\":2,\"b\":3}");

        assertThat(OPS.mergeToList(list, OPS.createInt(2)).result()).hasValueSatisfying(
                merged -> assertThat(merged).hasToString("[1,2]"));
        assertThat(OPS.mergeToList(OPS.empty(), OPS.createInt(2)).result()).hasValueSatisfying(
                merged -> assertThat(merged).hasToString("[2]"));
        assertThat(OPS.mergeToMap(map, OPS.createString("b"), OPS.createInt(5)).result()).hasValueSatisfying(
                merged -> assertThat(merged).hasToString("{\"a\":1,\"b\":5}"));
        assertThat(OPS.mergeToMap(OPS.empty(), OPS.createString("b"), OPS.createInt(5)).result())
                .hasValueSatisfying(merged -> assertThat(merged).hasToString("{\"b\":5}"));
        assertThat(OPS.mergeToMap(map, other).result()).hasValueSatisfying(
                merged -> assertThat(merged).hasToString("{\"a\":2,\"b\":3}"));
        assertThat(OPS.mergeToMap(map, OPS.empty()).result()).hasValueSatisfying(
                merged -> assertThat(merged).hasToString("{\"a\":1}"));
        assertThat(list).hasToString("[1]");
        assertThat(map).hasToString("{\"a\":1}");
    }

    @Test
    @DisplayName("refuses to merge into values that are neither containers nor null")
    void rejectsMergesIntoScalars() {
        final DataResult<JsonNode> intoString = OPS.mergeToList(OPS.createString("x"), OPS.createInt(1));
        final DataResult<JsonNode> numberKey = OPS.mergeToMap(OPS.emptyMap(), OPS.createInt(1), OPS.createInt(1));

        assertThat(intoString.error()).hasValue("Not an array: string");
        assertThat(OPS.mergeToMap(OPS.emptyList(), OPS.createString("a"), OPS.createInt(1)).error())
                .hasValue("Not an object: array");
        assertThat(numberKey.error()).hasValue("Key is not a string: number");
        assertThat(OPS.mergeToMap(OPS.createInt(1), OPS.emptyMap()).error())
                .hasValue("First argument is not an object: number");
        assertThat(OPS.mergeToMap(OPS.emptyMap(), OPS.emptyList()).error())
                .hasValue("Second argument is not an object: array");
    }

    @Test
    @DisplayName("converts a tree from another instance into an equal tree built with its own factory")
    void convertsFromAnotherInstance() throws Exception {
        final JsonNodeOps other = new JsonNodeOps(JsonNodeFactory.instance);
        final JsonNode tree = MAPPER.readTree(
                "{\"s\":\"x\",\"i\":1,\"d\":1.5,\"b\":true,\"n\":null,\"l\":[1,[2,{\"k\":\"v\"}]],\"m\":{}}");

        final JsonNode converted = OPS.convertTo(other, tree);

        assertThat(converted).isEqualTo(tree).isNotSameAs(tree);
        assertThat(OPS.convertTo(OPS, tree)).isSameAs(tree);
    }

    @Test
    @DisplayName("rejects null arguments with a NullPointerException naming the parameter")
    void rejectsNullArguments() {
        assertThatThrownBy(() -> new JsonNodeOps(null)).hasMessage("factory");
        assertThatThrownBy(() -> OPS.createString(null)).hasMessage("value");
        assertThatThrownBy(() -> OPS.getList(null)).hasMessage("input");
        assertThatThrownBy(() -> OPS.get(OPS.emptyMap(), null)).hasMessage("key");
        assertThatThrownBy(() -> OPS.set(OPS.emptyMap(), "a", null)).hasMessage("newValue");
        assertThatThrownBy(() -> OPS.convertTo(null, OPS.empty())).hasMessage("ops");
    }

    @Test
    @DisplayName("prints its name")
    void printsName() {
        assertThat(OPS).hasToString("JsonNodeOps");
    }
}
