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

package de.splatgames.parison.world.api.condition;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;
import org.assertj.core.groups.Tuple;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class ConditionCodecTest {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static final List<String> IDS = List.of(StableIds.next(), StableIds.next(), StableIds.next(),
            StableIds.next(), StableIds.next());

    public record Rule(@NotNull Condition when) {
        public static final Codec<Rule> CODEC = RecordCodecs.derive(Rule.class);
    }

    @NotNull
    static LongStream seeds() {
        return Seeds.of(25, LongStream.range(1, 1001).toArray());
    }

    @NotNull
    static Condition random(@NotNull final Random random, final int depth) {
        final int pick = depth >= 5 ? 3 + random.nextInt(6) : random.nextInt(9);
        return switch (pick) {
            case 0 -> new Condition.All(list(random, depth));
            case 1 -> new Condition.Any(list(random, depth));
            case 2 -> new Condition.Not(random(random, depth + 1));
            case 3 -> Terms.time(random.nextInt(1440), 1440 + random.nextInt(1440));
            case 4 -> Terms.flag(FlagRef.of("world-" + random.nextInt(3), IDS.get(random.nextInt(5))));
            case 5 -> Terms.variable(VariableRef.of("world-1", IDS.get(random.nextInt(5))),
                    List.of(Comparison.values()).get(random.nextInt(Comparison.values().length)), value(random));
            case 6 -> Terms.at(subject(random), LocationRef.of("map-" + random.nextInt(3), "obj-" + random.nextInt(9)));
            case 7 -> Terms.weekdays("mon", "tue");
            default -> new Condition.Term("acme.weather/raining", subject(random), Map.of());
        };
    }

    @NotNull
    private static List<Condition> list(@NotNull final Random random, final int depth) {
        final List<Condition> list = new ArrayList<>();
        final int size = random.nextInt(4);
        for (int index = 0; index < size; index++) {
            list.add(random(random, depth + 1));
        }
        return list;
    }

    @NotNull
    private static Subject subject(@NotNull final Random random) {
        return switch (random.nextInt(4)) {
            case 0 -> Subject.THIS;
            case 1 -> Subject.HERE;
            case 2 -> Subject.PLAYER;
            default -> new Subject.Named(DocumentRef.of("npc-" + random.nextInt(4)));
        };
    }

    @NotNull
    private static VariableValue value(@NotNull final Random random) {
        return switch (random.nextInt(3)) {
            case 0 -> new VariableValue.IntegerValue(random.nextLong());
            case 1 -> new VariableValue.DecimalValue(random.nextDouble() * 1000 - 500);
            default -> new VariableValue.TextValue("t" + random.nextInt(100));
        };
    }

    @NotNull
    private static JsonNode encode(@NotNull final Condition condition) {
        return Condition.CODEC.encodeStart(JsonNodeOps.INSTANCE, condition).result().orElseThrow();
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every condition survives encoding and decoding, alone and inside a derived record")
    void roundTrips(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 20; round++) {
            final Condition condition = random(random, 0);
            final JsonNode encoded = encode(condition);

            assertThat(Condition.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(condition);
            final Rule rule = new Rule(condition);
            final JsonNode wrapped = Rule.CODEC.encodeStart(JsonNodeOps.INSTANCE, rule).result().orElseThrow();
            assertThat(Rule.CODEC.parse(JsonNodeOps.INSTANCE, wrapped).result()).contains(rule);
            final JsonNode text = JSON.readTree(wrapped.toString());
            assertThat(Rule.CODEC.parse(JsonNodeOps.INSTANCE, text).result()).contains(rule);
        }
    }

    @Test
    @DisplayName("the wire shape is all, any, not and term with subject and params")
    void wireShape() {
        final Condition condition = new Condition.All(List.of(
                new Condition.Not(Terms.weekdays("sun")),
                new Condition.Term("acme.weather/raining", new Subject.Named(DocumentRef.of("npc-1")), Map.of()),
                new Condition.Any(List.of())));

        assertThat(encode(condition).toString()).isEqualTo("{\"all\":[{\"not\":{\"term\":\"core.world/weekday\","
                + "\"subject\":\"here\",\"params\":{\"weekdays\":[\"sun\"]}}},{\"term\":\"acme.weather/raining\","
                + "\"subject\":{\"character\":{\"document\":\"npc-1\"}}},{\"any\":[]}]}");
    }

    @Test
    @DisplayName("flags, variables, places and named characters in a condition are found as references")
    void references() {
        final Rule rule = new Rule(new Condition.Any(List.of(
                Terms.flag(FlagRef.of("world-1", IDS.get(0))),
                Terms.variable(VariableRef.of("world-1", IDS.get(1)), Comparison.AT_LEAST,
                        new VariableValue.IntegerValue(3)),
                Terms.at(new Subject.Named(DocumentRef.of("npc-1")), LocationRef.of("map-1", "obj-2")))));
        final JsonNode encoded = Rule.CODEC.encodeStart(JsonNodeOps.INSTANCE, rule).result().orElseThrow();

        assertThat(References.find(Rule.CODEC, encoded).result().orElseThrow())
                .extracting(FoundReference::kind, FoundReference::target)
                .contains(Tuple.tuple("document", "npc-1"), Tuple.tuple("document", "map-1"),
                        Tuple.tuple("core.map/location", "map-1#obj-2"));
        assertThat(References.find(Rule.CODEC, encoded).result().orElseThrow())
                .extracting(FoundReference::target)
                .anyMatch(target -> target.contains(IDS.get(0)))
                .anyMatch(target -> target.contains(IDS.get(1)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"all\"", "{}", "{\"all\":[],\"any\":[]}", "{\"all\":{}}", "{\"not\":1}",
            "{\"not\":{\"all\":[]},\"x\":1}", "{\"term\":\"season\",\"subject\":\"here\"}",
            "{\"term\":\"a.b/c\"}", "{\"term\":\"a.b/c\",\"subject\":\"nobody\"}",
            "{\"term\":\"a.b/c\",\"subject\":\"here\",\"params\":[]}",
            "{\"term\":\"a.b/c\",\"subject\":\"here\",\"extra\":true}", "{\"term\":1,\"subject\":\"here\"}",
            "{\"term\":\"a.b/c\",\"subject\":{\"character\":5}}"})
    @DisplayName("a malformed condition is refused as an error, never thrown")
    void refusesMalformed(@NotNull final String text) {
        assertThat(Condition.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(text)).error()).isPresent();
    }

    @Test
    @DisplayName("a condition nested deeper than the limit is refused; one at the limit is read")
    void depthLimit() {
        Condition deep = Condition.ALWAYS;
        for (int level = 0; level < ConditionJson.MAX_DEPTH; level++) {
            deep = new Condition.Not(deep);
        }
        assertThat(Condition.CODEC.parse(JsonNodeOps.INSTANCE, encode(deep)).result()).contains(deep);
        final Condition deeper = new Condition.Not(deep);
        assertThat(Condition.CODEC.parse(JsonNodeOps.INSTANCE, encode(deeper)).error()).isPresent();
    }

    @Test
    @DisplayName("a variable value is stored by its type and refuses a fraction for an integer")
    void variableValues() {
        for (final VariableValue value : List.of(new VariableValue.IntegerValue(Long.MIN_VALUE),
                new VariableValue.DecimalValue(2.0), new VariableValue.TextValue(""))) {
            final JsonNode encoded = VariableValue.CODEC.encodeStart(JsonNodeOps.INSTANCE, value).result()
                    .orElseThrow();
            assertThat(VariableValue.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(encoded.toString())).result())
                    .contains(value);
        }
        for (final String text : List.of("{\"integer\":1.5}", "{\"integer\":\"1\"}", "{\"decimal\":\"x\"}",
                "{\"text\":1}", "{}", "{\"integer\":1,\"text\":\"a\"}", "5")) {
            assertThat(VariableValue.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(text)).error())
                    .as(text).isPresent();
        }
    }
}
