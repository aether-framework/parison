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

package de.splatgames.parison.world.api.effect;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.List;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/**
 * Checks the stored form of changes and overrides: it is read back as written, and what this version does not know
 * is kept.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EffectCodecTest {

    public record Step(@NotNull List<Effect> effects, @NotNull WorldOverride under) {
        public static final Codec<Step> CODEC = RecordCodecs.derive(Step.class);
    }

    @NotNull
    static LongStream seeds() {
        return Seeds.of(25, LongStream.range(1, 1001).toArray());
    }

    @NotNull
    private static <A> JsonNode write(@NotNull final Codec<A> codec, @NotNull final A value) {
        return RandomEffects.JSON.readTree(codec.encodeStart(JsonNodeOps.INSTANCE, value).result().orElseThrow()
                .toString());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("changes and overrides are read back as they were written")
    void roundTrip(final long seed) {
        final Random random = new Random(seed);
        for (int step = 0; step < 40; step++) {
            final Step value = new Step(List.of(RandomEffects.effect(random), RandomEffects.effect(random)),
                    RandomEffects.override(random));
            final JsonNode json = write(Step.CODEC, value);
            final Step read = Step.CODEC.parse(JsonNodeOps.INSTANCE, json).result().orElseThrow();
            assertThat(read).isEqualTo(value).hasSameHashCodeAs(value);
            assertThat(write(Step.CODEC, read)).isEqualTo(json);
        }
    }

    @Test
    @DisplayName("the stored form is the documented one")
    void storedForm() {
        final String id = RandomEffects.IDS.getFirst();
        assertThat(write(Effect.CODEC, Effect.flag(FlagRef.of("world-1", id), true))).hasToString(
                "{\"set\":\"flag\",\"flag\":{\"world\":{\"document\":\"world-1\"},\"flag\":\"" + id
                        + "\"},\"value\":true}");
        assertThat(write(Effect.CODEC, Effect.fact(FactKey.count("acme.shops:item", "carrot"), Effect.Change.ADD,
                new VariableValue.IntegerValue(2))))
                .hasToString("{\"set\":\"fact\",\"fact\":{\"kind\":\"acme.shops:item\","
                + "\"subject\":\"carrot\",\"count\":true},\"change\":\"add\",\"value\":{\"integer\":2}}");
        assertThat(write(Effect.CODEC, Effect.time(1140))).hasToString("{\"set\":\"time\",\"minute\":1140}");
        assertThat(write(WorldOverride.CODEC, WorldOverride.builder().period("spring").minute(1140).build()))
                .hasToString("{\"minute\":1140,\"period\":\"spring\"}");
        assertThat(write(WorldOverride.CODEC, WorldOverride.builder().flag(FlagRef.of("world-1", id), false)
                .variable(VariableRef.of("world-1", id), new VariableValue.IntegerValue(3)).build()))
                .hasToString("{\"flags\":[{\"flag\":{\"world\":{\"document\":\"world-1\"},\"flag\":\"" + id
                        + "\"},\"value\":false}],\"variables\":[{\"variable\":{\"world\":{\"document\":\"world-1\"},"
                        + "\"variable\":\"" + id + "\"},\"value\":{\"integer\":3}}]}");
        assertThat(write(WorldOverride.CODEC, WorldOverride.EMPTY)).hasToString("{}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"set\":\"acme-later\",\"a\":{\"b\":[1,2.50,null,\"x\"]}}", "{\"set\":\"\"}",
            "{\"set\":\"time\",\"minute\":60,\"days\":2,\"note\":{\"k\":[]}}",
            "{\"set\":\"fact\",\"fact\":{\"kind\":\"acme.shops:item\",\"subject\":\"carrot\"},\"change\":\"set\","
                    + "\"value\":{\"text\":\"\"},\"why\":null}"})
    @DisplayName("a change of a later version and fields this version does not know are kept as they are")
    void keepsTheUnknown(@NotNull final String text) {
        final JsonNode json = RandomEffects.JSON.readTree(text);
        final Effect effect = RandomEffects.read(text);

        assertThat(write(Effect.CODEC, effect)).isEqualTo(json);
        assertThat(effect.name()).isEqualTo(json.get("set").stringValue());
        assertThat(effect.unknownFields()).allSatisfy(field -> assertThat(json.has(field)).isTrue());
        assertThat(effect.unknownFields().isEmpty()).isEqualTo("{\"set\":\"\"}".equals(text));
    }

    @Test
    @DisplayName("an override keeps the fields it does not know, also through its builder")
    void overrideKeepsTheUnknown() {
        final JsonNode json = RandomEffects.JSON.readTree("{\"minute\":60,\"moon\":{\"phase\":\"full\"}}");
        final WorldOverride read = WorldOverride.CODEC.parse(JsonNodeOps.INSTANCE, json).result().orElseThrow();

        assertThat(write(WorldOverride.CODEC, read)).isEqualTo(json);
        assertThat(write(WorldOverride.CODEC, read.toBuilder().minute(90).build()))
                .isEqualTo(RandomEffects.JSON.readTree("{\"minute\":90,\"moon\":{\"phase\":\"full\"}}"));
        assertThat(read).isNotEqualTo(WorldOverride.builder().minute(60).build());
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "{}", "{\"set\":1}", "{\"set\":\"flag\"}", "{\"set\":\"time\",\"minute\":1.5}",
            "{\"set\":\"time\",\"minute\":4000000000}", "{\"set\":\"time\",\"minute\":-1}",
            "{\"set\":\"input\",\"input\":\"a.b/c\",\"value\":3}",
            "{\"set\":\"fact\",\"fact\":{\"kind\":\"x\",\"subject\":\"s\"},\"change\":\"set\","
                    + "\"value\":{\"text\":\"\"}}",
            "{\"set\":\"fact\",\"fact\":{\"kind\":\"a.b:c\",\"subject\":\"s\",\"x\":1},\"change\":\"set\","
                    + "\"value\":{\"text\":\"\"}}",
            "{\"set\":\"fact\",\"fact\":{\"kind\":\"a.b:c\",\"subject\":\"s\"},\"change\":\"drop\","
                    + "\"value\":{\"text\":\"\"}}"})
    @DisplayName("a known change that is malformed is refused as an error, never thrown and never half read")
    void refusesMalformed(@NotNull final String text) {
        assertThat(Effect.CODEC.parse(JsonNodeOps.INSTANCE, RandomEffects.JSON.readTree(text)).error()).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "{\"minute\":\"x\"}", "{\"period\":\"Not a key\"}", "{\"dayOfPeriod\":0}",
            "{\"flags\":{\"a\":true}}", "{\"flags\":[{}]}", "{\"flags\":[true]}",
            "{\"flags\":[{\"flag\":\"a\",\"value\":true}]}",
            "{\"flags\":[{\"flag\":${flag}}]}", "{\"flags\":[{\"flag\":${flag},\"value\":1}]}",
            "{\"flags\":[{\"flag\":${flag},\"value\":true},{\"flag\":${flag},\"value\":false}]}",
            "{\"variables\":{\"a\":1}}", "{\"variables\":[{\"variable\":{},\"value\":{\"integer\":1}}]}",
            "{\"facts\":{}}",
            "{\"facts\":[{\"fact\":{\"kind\":\"a.b:c\",\"subject\":\"s\"}}]}"})
    @DisplayName("a malformed override is refused as an error")
    void refusesMalformedOverride(@NotNull final String text) {
        final String flag = write(FlagRef.CODEC, FlagRef.of("world-1", RandomEffects.IDS.getFirst())).toString();
        assertThat(WorldOverride.CODEC.parse(JsonNodeOps.INSTANCE, RandomEffects.JSON.readTree(text
                .replace("${flag}", flag))).error()).isPresent();
    }

    @Test
    @DisplayName("the flags and variables that changes and overrides name are found as references")
    void references() {
        final String id = RandomEffects.IDS.getFirst();
        final String other = RandomEffects.IDS.get(1);
        final Step step = new Step(List.of(Effect.flag(FlagRef.of("world-1", id), true),
                Effect.variable(VariableRef.of("world-1", other), Effect.Change.SET,
                        new VariableValue.IntegerValue(1))), WorldOverride.builder()
                .flag(FlagRef.of("world-2", id), false)
                .variable(VariableRef.of("world-2", other), new VariableValue.IntegerValue(2)).build());

        assertThat(References.find(Step.CODEC, Step.CODEC.encodeStart(JsonNodeOps.INSTANCE, step).result()
                .orElseThrow()).result().orElseThrow()).extracting(FoundReference::target)
                .contains("world-1#" + id, "world-1#" + other, "world-2#" + id, "world-2#" + other);
    }
}
