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
package de.splatgames.parison.glazz2d.npc.aspect;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.inherit.Resolution;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the engine aspect: its fields and defaults, how its values are read, and that its data survives storing and
 * inheritance in the Characters module, which does not know the Glazz2D module.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class EngineAspectTest {

    /**
     * The characters of one seed.
     */
    private static final int ROUNDS = 60;

    /**
     * The aspect of another module beside the engine aspect.
     */
    @NotNull
    private static final PayloadType OTHER = PayloadType.of(ModuleId.of("test.other"), "tag");

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("engine data survives writing, reading and inheritance unchanged, and reads as the model says")
    void survives(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < ROUNDS; round++) {
            final String when = "seed " + seed + " round " + round;
            final Optional<ObjectNode> archetypeEngine = random.nextInt(3) == 0 ? Optional.empty()
                    : Optional.of(data(random));
            final Optional<ObjectNode> ownEngine = random.nextInt(3) == 0 ? Optional.of(data(random))
                    : Optional.empty();
            final CharacterContent archetype = character("arch" + round, Optional.empty(), archetypeEngine, random);
            final CharacterContent character = character("char" + round,
                    Optional.of(new ArchetypeRef(DocumentRef.of("archetype-" + round))), ownEngine, random);

            for (final CharacterContent content : List.of(archetype, character)) {
                final JsonNode stored = CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content).result()
                        .orElseThrow();
                final CharacterContent read = CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, stored).result()
                        .orElseThrow();
                assertThat(engine(read.aspects())).as(when + " read").isEqualTo(engine(content.aspects()));
            }

            final Resolution resolution = Inheritance.resolve("character-" + round, character,
                    Archetypes.of(Map.of("archetype-" + round, archetype)));
            final Optional<ObjectNode> expected = ownEngine.isPresent() ? ownEngine : archetypeEngine;
            assertThat(engine(resolution.aspects())).as(when + " resolved").isEqualTo(expected);
            assertThat(EngineAspect.of(resolution.aspects())).as(when + " values")
                    .isEqualTo(expected.map(EngineAspectTest::model).orElse(EngineAspect.Values.DEFAULT));
        }
    }

    @Test
    @DisplayName("a new aspect starts with the engine's speeds and foot box, which pass the aspect's fields")
    void startData() {
        final JsonNode start = EngineAspect.ASPECT.startData();

        assertThat(EngineAspect.ASPECT.type()).isEqualTo(Glazz2dModule.ENGINE);
        assertThat(EngineAspect.ASPECT.inheritable()).isTrue();
        assertThat(EngineAspect.SCHEMA.check(start)).isEmpty();
        assertThat(EngineAspect.read(start)).isEqualTo(EngineAspect.Values.DEFAULT);
        assertThat(start.get(EngineAspect.WALK_SPEED).asDouble()).isEqualTo(60);
        assertThat(start.get(EngineAspect.RUN_SPEED).asDouble()).isEqualTo(120);
        assertThat(start.get(EngineAspect.FOOT_WIDTH).asInt()).isEqualTo(10);
        assertThat(start.get(EngineAspect.FOOT_HEIGHT).asInt()).isEqualTo(4);
        assertThat(start.has(EngineAspect.EMOTE_X)).isFalse();
        assertThat(EngineAspect.ASPECT.title().translations()).containsKeys("de", "ja");
    }

    @Test
    @DisplayName("values outside the fields' bounds fail the fields and read as the engine's defaults")
    void outOfBounds() {
        final ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put(EngineAspect.WALK_SPEED, 0.5);
        data.put(EngineAspect.FOOT_WIDTH, 0);
        data.put(EngineAspect.EMOTE_Y, 999);
        data.put(EngineAspect.EMOTE_X, "left");

        assertThat(EngineAspect.SCHEMA.check(data)).isNotEmpty();
        assertThat(EngineAspect.read(data)).isEqualTo(EngineAspect.Values.DEFAULT);
    }

    /**
     * Makes engine data: each field present or not, in bounds or, rarely, outside.
     *
     * @param random the random source
     * @return the data
     */
    @NotNull
    private static ObjectNode data(@NotNull final Random random) {
        final ObjectNode data = JsonNodeFactory.instance.objectNode();
        if (random.nextBoolean()) {
            data.put(EngineAspect.WALK_SPEED, random.nextInt(10) == 0 ? -3.0 : 1 + random.nextInt(300) / 2.0);
        }
        if (random.nextBoolean()) {
            data.put(EngineAspect.RUN_SPEED, random.nextInt(10) == 0 ? 5000.0 : 1 + random.nextInt(900));
        }
        if (random.nextBoolean()) {
            data.put(EngineAspect.FOOT_WIDTH, random.nextInt(10) == 0 ? 0 : 1 + random.nextInt(32));
        }
        if (random.nextBoolean()) {
            data.put(EngineAspect.FOOT_HEIGHT, 1 + random.nextInt(16));
        }
        if (random.nextBoolean()) {
            data.put(EngineAspect.EMOTE_X, random.nextInt(41) - 20);
        }
        if (random.nextBoolean()) {
            data.put(EngineAspect.EMOTE_Y, random.nextInt(10) == 0 ? 900 : -random.nextInt(60));
        }
        return data;
    }

    /**
     * Reads engine data the simple way, as the model of {@link EngineAspect#read(JsonNode)}.
     *
     * @param data the data
     * @return the values
     */
    @NotNull
    private static EngineAspect.Values model(@NotNull final ObjectNode data) {
        final double walk = data.has(EngineAspect.WALK_SPEED) ? data.get(EngineAspect.WALK_SPEED).asDouble() : 60;
        final double run = data.has(EngineAspect.RUN_SPEED) ? data.get(EngineAspect.RUN_SPEED).asDouble() : 120;
        final int width = data.has(EngineAspect.FOOT_WIDTH) ? data.get(EngineAspect.FOOT_WIDTH).asInt() : 10;
        final int height = data.has(EngineAspect.FOOT_HEIGHT) ? data.get(EngineAspect.FOOT_HEIGHT).asInt() : 4;
        final OptionalInt x = data.has(EngineAspect.EMOTE_X)
                ? OptionalInt.of(data.get(EngineAspect.EMOTE_X).asInt()) : OptionalInt.empty();
        final OptionalInt y = data.has(EngineAspect.EMOTE_Y) && Math.abs(data.get(EngineAspect.EMOTE_Y).asInt()) <= 256
                ? OptionalInt.of(data.get(EngineAspect.EMOTE_Y).asInt()) : OptionalInt.empty();
        return new EngineAspect.Values(walk >= 1 && walk <= 960 ? walk : 60, run >= 1 && run <= 960 ? run : 120,
                width >= 1 ? width : 10, height, x, y);
    }

    /**
     * Makes a character with an aspect of another module and, if given, the engine aspect, in random order.
     *
     * @param key      the character's key
     * @param inherits the archetype, or empty
     * @param engine   the engine data, or empty for none
     * @param random   the random source
     * @return the character
     */
    @NotNull
    private static CharacterContent character(@NotNull final String key, @NotNull final Optional<ArchetypeRef> inherits,
                                              @NotNull final Optional<ObjectNode> engine,
                                              @NotNull final Random random) {
        final List<ContributedPayload> aspects = new ArrayList<>();
        aspects.add(new ContributedPayload(OTHER, new DataVersion(1 + random.nextInt(3)),
                JsonNodeFactory.instance.objectNode().put("tag", key)));
        engine.ifPresent(data -> aspects.add(random.nextInt(2), new ContributedPayload(Glazz2dModule.ENGINE,
                Glazz2dModule.EngineData.CURRENT, data)));
        return new CharacterContent(key, List.of(), inherits, CharacterValues.INHERIT_ALL, aspects, Map.of(),
                OptionalInt.empty());
    }

    /**
     * Finds the engine data among aspects.
     *
     * @param aspects the aspects
     * @return the engine data, or empty if there is none
     */
    @NotNull
    private static Optional<JsonNode> engine(@NotNull final List<ContributedPayload> aspects) {
        return aspects.stream().filter(aspect -> aspect.type().equals(Glazz2dModule.ENGINE))
                .map(ContributedPayload::data).findFirst();
    }
}
