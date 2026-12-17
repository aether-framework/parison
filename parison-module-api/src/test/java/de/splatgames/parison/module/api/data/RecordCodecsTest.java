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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.result.DataResult;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the codecs {@link RecordCodecs} derives, encoding into and decoding from Jackson trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordCodecsTest {

    /**
     * The lookup of this test class, which reaches the private records below.
     */
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    /**
     * Parses expected and input JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A color, encoded by name.
     */
    private enum Color {

        /**
         * Red.
         */
        RED,

        /**
         * Green.
         */
        GREEN
    }

    /**
     * A record with a component of every scalar type.
     *
     * @param flag     a boolean
     * @param small    a byte
     * @param medium   a short
     * @param number   an int
     * @param big      a long
     * @param ratio    a float
     * @param precise  a double
     * @param text     a string
     * @param color   an enum
     * @param boxed    a boxed int
     */
    private record Scalars(boolean flag, byte small, short medium, int number, long big, float ratio, double precise,
                           @NotNull String text, @NotNull Color color, @NotNull Integer boxed) {
    }

    /**
     * A record with collections, an optional and a nested record.
     *
     * @param tags     a list
     * @param counts   a map
     * @param label    an optional
     * @param position a nested record
     */
    private record Container(@NotNull List<String> tags, @NotNull Map<String, Integer> counts,
                             @NotNull Optional<String> label, @NotNull Position position) {
    }

    /**
     * A small nested record.
     *
     * @param x the column
     * @param y the row
     */
    private record Position(int x, int y) {
    }

    /**
     * A record that contains itself.
     *
     * @param name     the node name
     * @param children the child nodes
     */
    private record Node(@NotNull String name, @NotNull List<Node> children) {
    }

    /**
     * A record whose constructor validates its input.
     *
     * @param percent a value from 0 to 100
     */
    private record Percent(int percent) {

        /**
         * Validates the value.
         *
         * @throws IllegalArgumentException if the value is outside 0 to 100
         */
        @SuppressWarnings("RequireJavadocComplete")
        Percent {
            if (percent < 0 || percent > 100) {
                throw new IllegalArgumentException("percent must be from 0 to 100, was " + percent);
            }
        }
    }

    /**
     * A class with a hand-written codec that takes over inside derived records.
     *
     * <p>Its {@code CODEC} is public and looks unused because the derivation reads it by reflection.
     *
     * @param text the wrapped text
     */
    @SuppressWarnings({"UnusedVariable", "EffectivelyPrivate"})
    private record Upper(@NotNull String text) {

        /**
         * Encodes the text in upper case and decodes it as it is.
         */
        public static final Codec<Upper> CODEC = Codecs.STRING.xmap(Upper::new,
                upper -> upper.text().toUpperCase(Locale.ROOT));
    }

    /**
     * A record that uses the hand-written codec of {@link Upper}.
     *
     * @param value the wrapped value
     */
    private record UsesUpper(@NotNull Upper value) {
    }

    /**
     * A record with an array component, which cannot be derived; the array is the point of the fixture.
     *
     * @param values the values
     */
    @SuppressWarnings("ArrayRecordComponent")
    private record WithArray(int @NotNull [] values) {
    }

    /**
     * A record with a wildcard component, which cannot be derived.
     *
     * @param values the values
     */
    private record WithWildcard(@NotNull List<? extends Number> values) {
    }

    /**
     * A record with a raw list component, which cannot be derived.
     *
     * @param values the values
     */
    @SuppressWarnings("rawtypes")
    private record WithRawList(@NotNull List values) {
    }

    /**
     * A record with a non-string map key, which cannot be derived.
     *
     * @param values the values
     */
    private record WithIntegerKeys(@NotNull Map<Integer, String> values) {
    }

    /**
     * A record with a component of an unsupported class.
     *
     * @param value the value
     */
    private record WithObject(@NotNull Object value) {
    }

    @Test
    @DisplayName("encodes every scalar type in declaration order and decodes it back")
    void roundTripsScalars() {
        final Codec<Scalars> codec = RecordCodecs.derive(LOOKUP, Scalars.class);
        final Scalars value = new Scalars(true, (byte) 1, (short) 2, 3, 4L, 0.5f, 0.25, "t", Color.GREEN, 5);

        final JsonNode encoded = encode(codec, value);

        assertThat(encoded).hasToString("{\"flag\":true,\"small\":1,\"medium\":2,\"number\":3,\"big\":4,"
                + "\"ratio\":0.5,\"precise\":0.25,\"text\":\"t\",\"color\":\"GREEN\",\"boxed\":5}");
        assertThat(decode(codec, encoded.toString()).result()).hasValue(value);
    }

    @Test
    @DisplayName("encodes lists, maps, present optionals and nested records, keeping map order")
    void roundTripsContainers() {
        final Codec<Container> codec = RecordCodecs.derive(LOOKUP, Container.class);
        final Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("z", 1);
        counts.put("a", 2);
        final Container value = new Container(List.of("x", "y"), counts, Optional.of("l"), new Position(3, 4));

        final JsonNode encoded = encode(codec, value);

        assertThat(encoded).hasToString("{\"tags\":[\"x\",\"y\"],\"counts\":{\"z\":1,\"a\":2},\"label\":\"l\","
                + "\"position\":{\"x\":3,\"y\":4}}");
        final Container decoded = decode(codec, encoded.toString()).result().orElseThrow();
        assertThat(decoded).isEqualTo(value);
        assertThat(decoded.counts().keySet()).containsExactly("z", "a");
    }

    @Test
    @DisplayName("leaves out empty optionals and decodes missing optionals, lists and maps as empty")
    void treatsMissingOptionalsAndCollectionsAsEmpty() {
        final Codec<Container> codec = RecordCodecs.derive(LOOKUP, Container.class);
        final Container value = new Container(List.of(), Map.of(), Optional.empty(), new Position(0, 0));

        assertThat(encode(codec, value)).hasToString("{\"tags\":[],\"counts\":{},\"position\":{\"x\":0,\"y\":0}}");
        assertThat(decode(codec, "{\"position\":{\"x\":0,\"y\":0}}").result()).hasValue(value);
    }

    @Test
    @DisplayName("decodes lists and maps as unmodifiable collections")
    void decodesUnmodifiableCollections() {
        final Codec<Container> codec = RecordCodecs.derive(LOOKUP, Container.class);
        final Container decoded = decode(codec,
                "{\"tags\":[\"a\"],\"counts\":{\"a\":1},\"position\":{\"x\":0,\"y\":0}}").result().orElseThrow();

        assertThatThrownBy(() -> decoded.tags().add("b")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> decoded.counts().put("b", 2)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("ignores fields the record does not know")
    void ignoresUnknownFields() {
        final Codec<Position> codec = RecordCodecs.derive(LOOKUP, Position.class);

        assertThat(decode(codec, "{\"x\":1,\"y\":2,\"z\":3}").result()).hasValue(new Position(1, 2));
    }

    @Test
    @DisplayName("reports a missing required field with its name and the record")
    void reportsMissingField() {
        final Codec<Position> codec = RecordCodecs.derive(LOOKUP, Position.class);

        assertThat(decode(codec, "{\"x\":1}").error()).hasValue("Missing field 'y' of Position");
    }

    @Test
    @DisplayName("reports a wrongly typed field with the record and field name")
    void reportsWrongType() {
        final Codec<Position> codec = RecordCodecs.derive(LOOKUP, Position.class);
        final Codec<Container> container = RecordCodecs.derive(LOOKUP, Container.class);

        assertThat(decode(codec, "{\"x\":\"one\",\"y\":2}").error()).hasValueSatisfying(
                message -> assertThat(message).startsWith("Position.x: "));
        assertThat(decode(codec, "[1,2]").error()).hasValue("Position must be a map");
        assertThat(decode(container, "{\"counts\":{\"a\":\"one\"},\"position\":{\"x\":0,\"y\":0}}").error())
                .hasValueSatisfying(message -> assertThat(message).startsWith("Container.counts: Map key \"a\": "));
    }

    @Test
    @DisplayName("reports an unknown enum constant with the valid names")
    void reportsUnknownEnumConstant() {
        final Codec<Scalars> codec = RecordCodecs.derive(LOOKUP, Scalars.class);

        assertThat(decode(codec, "{\"flag\":true,\"small\":1,\"medium\":2,\"number\":3,\"big\":4,\"ratio\":0.5,"
                + "\"precise\":0.25,\"text\":\"t\",\"color\":\"BLUE\",\"boxed\":5}").error())
                .hasValueSatisfying(message -> assertThat(message)
                        .isEqualTo("Scalars.color: Unknown Color \"BLUE\"; expected one of RED, GREEN"));
    }

    @Test
    @DisplayName("applies the canonical constructor's validation to decoded data")
    void appliesConstructorValidation() {
        final Codec<Percent> codec = RecordCodecs.derive(LOOKUP, Percent.class);

        assertThat(decode(codec, "{\"percent\":50}").result()).hasValue(new Percent(50));
        assertThat(decode(codec, "{\"percent\":150}").error())
                .hasValue("Percent rejected the decoded values: percent must be from 0 to 100, was 150");
    }

    @Test
    @DisplayName("fails encoding for a null component")
    void rejectsNullComponentOnEncode() {
        final Codec<Node> codec = RecordCodecs.derive(LOOKUP, Node.class);

        assertThat(codec.encodeStart(JsonNodeOps.INSTANCE, new Node(null, List.of())).error())
                .hasValue("Component 'name' of Node is null");
    }

    @Test
    @DisplayName("derives records that contain themselves")
    void derivesSelfContainingRecords() {
        final Codec<Node> codec = RecordCodecs.derive(LOOKUP, Node.class);
        final Node tree = new Node("root", List.of(new Node("a", List.of(new Node("a1", List.of()))),
                new Node("b", List.of())));

        final JsonNode encoded = encode(codec, tree);

        assertThat(encoded).hasToString("{\"name\":\"root\",\"children\":[{\"name\":\"a\",\"children\":"
                + "[{\"name\":\"a1\",\"children\":[]}]},{\"name\":\"b\",\"children\":[]}]}");
        assertThat(decode(codec, encoded.toString()).result()).hasValue(tree);
    }

    @Test
    @DisplayName("uses a type's own public static final CODEC instead of deriving it")
    void usesDeclaredCodec() {
        final Codec<UsesUpper> codec = RecordCodecs.derive(LOOKUP, UsesUpper.class);

        assertThat(encode(codec, new UsesUpper(new Upper("abc")))).hasToString("{\"value\":\"ABC\"}");
    }

    @Test
    @DisplayName("derives a public record through the public lookup, as its own CODEC constant")
    void derivesPublicRecordThroughPublicLookup() {
        final PublicEntry entry = new PublicEntry("greeting", Map.of("en", "Hello"), Optional.empty());

        final JsonNode encoded = encode(PublicEntry.CODEC, entry);

        assertThat(encoded).hasToString("{\"key\":\"greeting\",\"values\":{\"en\":\"Hello\"}}");
        assertThat(decode(PublicEntry.CODEC, encoded.toString()).result()).hasValue(entry);
    }

    @Test
    @DisplayName("refuses a private record through the public lookup, naming the record")
    void rejectsInaccessibleRecord() {
        assertThatThrownBy(() -> RecordCodecs.derive(Position.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(Position.class.getName());
    }

    @Test
    @DisplayName("rejects unsupported component types when deriving, naming the component")
    void rejectsUnsupportedTypes() {
        final List<String> messages = new ArrayList<>();
        for (final Class<? extends Record> type : List.of(WithArray.class, WithWildcard.class, WithRawList.class,
                WithIntegerKeys.class, WithObject.class)) {
            assertThatThrownBy(() -> RecordCodecs.derive(LOOKUP, type))
                    .isInstanceOf(IllegalArgumentException.class)
                    .satisfies(thrown -> messages.add(Objects.requireNonNull(thrown.getMessage())));
        }

        assertThat(messages.get(0)).startsWith("Unsupported array type int[] in component 'values' of ");
        assertThat(messages.get(1)).startsWith("Unsupported type ? extends java.lang.Number in component 'values'");
        assertThat(messages.get(2)).startsWith("Raw type java.util.List in component 'values'");
        assertThat(messages.get(3)).startsWith("Unsupported map key type in component 'values'");
        assertThat(messages.get(4)).startsWith("Unsupported type java.lang.Object in component 'value'");
    }

    @Test
    @DisplayName("rejects classes that are not records and null arguments")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void rejectsNonRecordsAndNull() {
        assertThatThrownBy(() -> RecordCodecs.derive(LOOKUP, (Class) String.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("java.lang.String is not a record");
        assertThatThrownBy(() -> RecordCodecs.derive(null)).hasMessage("type");
        assertThatThrownBy(() -> RecordCodecs.derive(null, Position.class)).hasMessage("lookup");
    }

    /**
     * Encodes a value and fails the test if encoding fails.
     *
     * @param <A>   the value type
     * @param codec the codec under test
     * @param value the value to encode
     * @return the encoded tree
     */
    @NotNull
    private static <A> JsonNode encode(@NotNull final Codec<A> codec, @NotNull final A value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).getOrThrow(AssertionError::new);
    }

    /**
     * Decodes JSON text.
     *
     * @param <A>   the value type
     * @param codec the codec under test
     * @param json  the JSON text
     * @return the decode result
     */
    @NotNull
    private static <A> DataResult<A> decode(@NotNull final Codec<A> codec, @NotNull final String json) {
        return codec.parse(JsonNodeOps.INSTANCE, MAPPER.readTree(json));
    }
}
