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

package de.splatgames.parison.npc.character;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.PartChoice;
import de.splatgames.parison.npc.api.cast.Activity;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.cast.RelationType;
import de.splatgames.parison.npc.api.cast.Role;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.expression.Expression;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.PartRef;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.relation.Relation;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.api.social.Birthday;
import de.splatgames.parison.npc.api.social.GiftPreference;
import de.splatgames.parison.npc.api.social.Social;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests the stored form of characters, archetypes and the cast: frozen fixtures load to the expected values and the
 * values write exactly the fixtures, and random characters survive storing and loading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CharacterCodecTest {

    /**
     * Reads and writes JSON text.
     */
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /**
     * The JSON node factory.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * A table of translated strings.
     */
    private static final String TABLE = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e01";

    /**
     * A map.
     */
    private static final String MAP = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e02";

    /**
     * The world.
     */
    private static final String WORLD = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e03";

    /**
     * A rig.
     */
    private static final String RIG = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e04";

    /**
     * The cast.
     */
    private static final String CAST = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e05";

    /**
     * An archetype.
     */
    private static final String ARCHETYPE = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e06";

    /**
     * Another character.
     */
    private static final String FRIEND = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e07";

    /**
     * An activity of the cast.
     */
    private static final String SELLING = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e08";

    /**
     * An expression of the cast.
     */
    private static final String HAPPY = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e09";

    /**
     * An image file.
     */
    private static final UUID IMAGE = UUID.fromString("3f2a1b4c-5d6e-4f70-8a9b-0c1d2e3f4a5b");

    @Test
    @DisplayName("the full character fixture loads to every value and writes the fixture back exactly")
    void fullGolden() throws IOException {
        golden("/golden/character-v2.json", full());
    }

    @Test
    @DisplayName("a character that only has a key loads with empty lists and inherits every value")
    void minimalGolden() throws IOException {
        golden("/golden/character-minimal-v1.json", new CharacterContent("mira", List.of(), Optional.empty(),
                CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.empty()));
        final CharacterContent bare = CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE,
                JSON.readTree("{\"key\":\"mira\"}")).result().orElseThrow();
        assertThat(bare.values()).isEqualTo(CharacterValues.INHERIT_ALL);
        assertThat(bare.formerKeys()).isEmpty();
    }

    @Test
    @DisplayName("the cast fixture loads to every value and writes the fixture back exactly")
    void castGolden() throws IOException {
        final CastContent cast = new CastContent(List.of(new Role("merchant", "Merchant")),
                List.of(new Activity(SELLING, "selling", "Selling")),
                List.of(new Expression(HAPPY, "happy", "Happy")),
                List.of(new RelationType("parent", "Parent", "child"), new RelationType("child", "Child", "parent"),
                        new RelationType("friend", "Friend", "friend")),
                FieldSchema.of(Field.of("health", LocalizedText.of("Health"), FieldType.INT).asMandatory()),
                true, false);
        final JsonNode stored = golden("/golden/cast-v1.json", cast, CastContent.CODEC);
        assertThat(stored.isObject()).isTrue();
    }

    @Test
    @DisplayName("broken stored characters are refused with a message, not loaded half")
    void refusesBroken() {
        for (final String text : List.of("{}", "{\"key\":\"Mira\"}", "{\"key\":\"mira\",\"formerKeys\":[\"mira\"]}",
                "{\"key\":\"mira\",\"instanceLimit\":0}", "{\"key\":\"mira\",\"fields\":{\"Bad Id\":1}}",
                "[]", "{\"key\":\"mira\",\"values\":{\"schedule\":{\"planSets\":[{\"id\":\"x\"}]}}}")) {
            assertThat(CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(text)).error())
                    .as(text).isPresent();
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a random character is the same after storing it as JSON text and loading it")
    void roundTrip(final long seed) {
        final RandomCharacters project = new RandomCharacters(seed);
        for (int index = 0; index < 5; index++) {
            final CharacterContent content = project.character("c" + index);
            final JsonNode encoded = CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content)
                    .result().orElseThrow();
            final JsonNode stored = JSON.readTree(JSON.writeValueAsString(encoded));
            final CharacterContent loaded = CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, stored)
                    .result().orElseThrow();
            assertThat(loaded).as("seed %d", seed).isEqualTo(content);
            assertThat(CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, loaded).result().orElseThrow())
                    .isEqualTo(stored);
        }
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 301).toArray());
    }

    /**
     * Makes a character that sets every value once.
     *
     * @return the character
     */
    @NotNull
    static CharacterContent full() {
        final RigRef rig = new RigRef(DocumentRef.of(RIG));
        final Look layered = new Look.Layered(rig, "adult",
                Map.of("hair", new PartChoice(new PartRef(DocumentRef.of(RIG),
                        "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e10"))),
                true);
        final Condition winter = Terms.flag(FlagRef.of(WORLD, "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e11"));
        final Stop stall = new Stop("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e12",
                LocationRef.of(MAP, "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e13"), new StopTime.ArriveBy(480),
                Optional.empty(), Optional.of(new ActivityRef(DocumentRef.of(CAST), SELLING)));
        final Schedule schedule = new Schedule(List.of(new PlanSet("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e14", "Always",
                Condition.ALWAYS, List.of(new Plan("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e15", "Market day", winter,
                        new PlanBody.Stops(List.of(stall)))), NoPlanOutcome.STAY_HOME)));
        final CharacterValues values = new CharacterValues(
                Optional.of(StringRef.of(TABLE, "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e16")),
                Optional.of(StringRef.of(TABLE, "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e17")),
                Optional.of("merchant"),
                Optional.of(List.of(new Home("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e18", Condition.ALWAYS,
                        LocationRef.of(MAP, "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e19")))),
                Optional.of(new Appearance(layered, List.of())),
                Optional.of(Map.of(HAPPY, AssetRef.pinned(IMAGE, 3))),
                Optional.of(schedule),
                Optional.of(List.of(new Relation("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e20",
                        new CharacterRef(DocumentRef.of(FRIEND)), "friend", "Met at the market"))),
                Optional.of(new Social(Optional.of(new Birthday("spring", 12)), false,
                        List.of(new GiftPreference("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e21", "apple",
                                GiftPreference.Reaction.LOVE)))),
                Optional.of(1.5));
        return new CharacterContent("mira_smith", List.of("mira"),
                Optional.of(new ArchetypeRef(DocumentRef.of(ARCHETYPE))), values,
                List.of(new ContributedPayload(PayloadType.of(ModuleId.of("acme.quests"), "giver"),
                        new DataVersion(2), NODES.objectNode().put("quest", "q1"))),
                Map.of("health", NODES.numberNode(80), "lore", NODES.objectNode().put("document", TABLE),
                        "voice", NODES.objectNode().put("asset", IMAGE.toString())),
                OptionalInt.of(1));
    }

    /**
     * Checks a character fixture both ways.
     *
     * @param resource the fixture
     * @param expected the value it holds
     * @throws IOException if the fixture cannot be read
     */
    private static void golden(@NotNull final String resource, @NotNull final CharacterContent expected)
            throws IOException {
        golden(resource, expected, CharacterContent.CODEC);
    }

    /**
     * Checks a fixture both ways: it loads to the value, and the value writes the fixture.
     *
     * @param <T>      the value type
     * @param resource the fixture
     * @param expected the value it holds
     * @param codec    the codec
     * @return the fixture's JSON
     * @throws IOException if the fixture cannot be read
     */
    @NotNull
    private static <T> JsonNode golden(@NotNull final String resource, @NotNull final T expected,
                                       @NotNull final Codec<T> codec)
            throws IOException {
        final JsonNode stored;
        try (InputStream in = Objects.requireNonNull(CharacterCodecTest.class.getResourceAsStream(resource),
                resource)) {
            stored = JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        final JsonNode written = codec.encodeStart(JsonNodeOps.INSTANCE, expected).result().orElseThrow();
        assertThat(written).as("written %s", written).isEqualTo(stored);
        assertThat(codec.parse(JsonNodeOps.INSTANCE, stored).result().orElseThrow()).isEqualTo(expected);
        return stored;
    }
}
