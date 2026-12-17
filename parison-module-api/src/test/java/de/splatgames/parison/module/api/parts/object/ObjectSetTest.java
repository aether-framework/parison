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

package de.splatgames.parison.module.api.parts.object;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.fixture.Plot;
import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartedContent;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link ObjectSet} and {@link ObjectBucket}: buckets by anchor, keys, the codec of a bucket and the refusals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class ObjectSetTest {

    /**
     * Reads JSON for the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The id of the well.
     */
    private static final String WELL = "019a0000-0000-7000-8000-000000000001";

    /**
     * The id of the gate.
     */
    private static final String GATE = "019a0000-0000-7000-8000-000000000002";

    @Test
    @DisplayName("files each object into the bucket of its anchor, and a move across a line changes its bucket only")
    void buckets() {
        final ObjectSet<Plot.Spot> spots = new ObjectSet<>();
        spots.put(WELL, new Plot.Spot("well", 140.0, 62.0));
        spots.put(GATE, new Plot.Spot("gate", -0.5, 600.0));
        final PartedContent.Builder<Plot.Head> builder = PartedContent.builder(new Plot.Head(8, 8));
        spots.toParts(builder, Plot.SPOTS, "spots");

        assertThat(builder.build().keys()).extracting(PartKey::value).containsExactly("spots/spots/-1,1",
                "spots/spots/0,0");

        assertThat(spots.put(WELL, new Plot.Spot("well", 520.0, 62.0))).hasValue(new Plot.Spot("well", 140.0,
                62.0));
        final PartedContent.Builder<Plot.Head> moved = PartedContent.builder(new Plot.Head(8, 8));
        spots.toParts(moved, Plot.SPOTS, "spots");
        final PartedContent<Plot.Head> content = moved.build();
        assertThat(content.keys()).extracting(PartKey::value).containsExactly("spots/spots/-1,1",
                "spots/spots/1,0");
        assertThat(ObjectSet.fromParts(content, Plot.SPOTS, "spots")).isEqualTo(spots).hasSameHashCodeAs(spots);
        assertThat(spots.find(WELL)).hasValue(new Plot.Spot("well", 520.0, 62.0));
        assertThat(spots.remove(GATE)).isPresent();
        assertThat(spots.remove(GATE)).isEmpty();
        assertThat(spots.size()).isEqualTo(1);
        assertThat(spots.objects()).containsOnlyKeys(WELL);
        assertThat(spots).hasToString("ObjectSet[1 objects]");
    }

    @Test
    @DisplayName("a bucket encodes as an object from id to object, sorted by id")
    void bucketCodec() {
        final Map<String, Plot.Spot> objects = new TreeMap<>(Map.of(GATE, new Plot.Spot("gate", 1.0, 2.0), WELL,
                new Plot.Spot("well", 3.0, 4.0)));

        final JsonNode json = Plot.SPOTS.codec().encodeStart(JsonNodeOps.INSTANCE, new ObjectBucket<>(
                new TreeMap<>(objects))).result().orElseThrow();

        assertThat(json.toString()).isEqualTo("{\"" + WELL + "\":{\"name\":\"well\",\"x\":3.0,\"y\":4.0},\"" + GATE
                + "\":{\"name\":\"gate\",\"x\":1.0,\"y\":2.0}}");
        assertThat(Plot.SPOTS.codec().parse(JsonNodeOps.INSTANCE, json).result()).hasValueSatisfying(bucket ->
                assertThat(bucket.objects()).isEqualTo(objects));
        assertThat(Plot.SPOTS.codec().parse(JsonNodeOps.INSTANCE, MAPPER.readTree("{}")).error())
                .hasValueSatisfying(message -> assertThat(message).contains("at least one object"));
        assertThat(Plot.SPOTS.codec().parse(JsonNodeOps.INSTANCE, MAPPER.readTree(
                "{\"nope\":{\"name\":\"a\",\"x\":1,\"y\":1}}")).error())
                .hasValueSatisfying(message -> assertThat(message).contains("no stable id"));
    }

    @Test
    @DisplayName("refuses ids that are not stable, anchors that are not finite, and an id in two buckets")
    void refusals() {
        final ObjectSet<Plot.Spot> spots = new ObjectSet<>();

        assertThatThrownBy(() -> spots.put("well", new Plot.Spot("well", 0, 0)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no stable id");
        assertThatThrownBy(() -> spots.put(WELL, new Plot.Spot("well", Double.NaN, 0)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no position");
        assertThatThrownBy(() -> spots.put(WELL, new Plot.Spot("well", 0, ObjectSet.MAX_POSITION * 2)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ObjectBucket<>(new TreeMap<>(Map.of(WELL, new Plot.Spot("w", Double.NaN, 0)))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("anchored at NaN");
        final PartedContent<Plot.Head> twice = PartedContent.builder(new Plot.Head(1, 1))
                .part(Plot.SPOTS, ObjectSet.key(Plot.SPOTS, "spots", 0, 0), new ObjectBucket<>(new TreeMap<>(Map.of(
                        WELL, new Plot.Spot("a", 1, 1)))))
                .part(Plot.SPOTS, ObjectSet.key(Plot.SPOTS, "spots", 1, 0), new ObjectBucket<>(new TreeMap<>(Map.of(
                        WELL, new Plot.Spot("b", 600, 1)))))
                .build();
        assertThatThrownBy(() -> ObjectSet.fromParts(twice, Plot.SPOTS, "spots"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("two buckets");
    }

    @Test
    @DisplayName("names and parses bucket keys and computes buckets rounding toward negative infinity")
    void keys() {
        assertThat(ObjectSet.bucketOf(-0.1)).isEqualTo(-1);
        assertThat(ObjectSet.bucketOf(511.9)).isZero();
        assertThat(ObjectSet.bucketOf(512)).isEqualTo(1);
        assertThat(ObjectSet.key(Plot.SPOTS, "spots", -1, 2).value()).isEqualTo("spots/spots/-1,2");
        assertThat(ObjectSet.bucketOf(PartKey.of("spots/spots/-1,2"), Plot.SPOTS, "spots")).containsExactly(-1, 2);
        assertThat(ObjectSet.bucketOf(PartKey.of("spots/other/-1,2"), Plot.SPOTS, "spots")).isNull();
        assertThat(ObjectSet.isObjectKind(Plot.SPOTS)).isTrue();
        assertThat(ObjectSet.isObjectKind(Plot.TILES)).isFalse();
        assertThat(ObjectSet.isPosition(Double.POSITIVE_INFINITY)).isFalse();
        assertThatThrownBy(() -> ObjectSet.kind("spots", NotARecord.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not a record");
    }

    @Test
    @DisplayName("a copy shares no map with the original")
    void copies() {
        final ObjectSet<Plot.Spot> spots = new ObjectSet<>();
        spots.put(WELL, new Plot.Spot("well", 1, 1));
        final ObjectSet<Plot.Spot> copy = spots.copy();

        copy.remove(WELL);

        assertThat(spots.isEmpty()).isFalse();
        assertThat(copy.isEmpty()).isTrue();
    }

    /**
     * An anchored type that is not a record, which no codec can be derived from.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NotARecord implements Anchored {

        /**
         * Returns zero.
         *
         * @return zero
         */
        @Override
        public double x() {
            return 0;
        }

        /**
         * Returns zero.
         *
         * @return zero
         */
        @Override
        public double y() {
            return 0;
        }
    }
}
