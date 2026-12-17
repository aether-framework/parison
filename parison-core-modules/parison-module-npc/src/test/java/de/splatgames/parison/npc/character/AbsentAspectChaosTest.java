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
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.inherit.Resolution;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs random characters and archetypes that carry aspects of modules that are not loaded through everything the
 * characters module does with stored data: writing and reading, the step from relation kinds as names to keys, and
 * inheritance. The data of an absent module survives every step byte for byte, and an inherited aspect is the
 * archetype's data unchanged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AbsentAspectChaosTest {

    /**
     * Writes JSON in one fixed form, for byte comparisons.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Makes JSON nodes.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The rounds of one seed.
     */
    private static final int ROUNDS = 40;

    /**
     * The aspect types of absent modules.
     */
    private static final List<PayloadType> TYPES = List.of(
            PayloadType.of(ModuleId.of("acme.absent"), "mood"),
            PayloadType.of(ModuleId.of("acme.absent"), "giver"),
            PayloadType.of(ModuleId.of("other.gone"), "lore"));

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
    @DisplayName("the aspect data of absent modules survives writing, reading, migration and inheritance unchanged")
    void survives(final long seed) {
        final Random random = new Random(seed);
        final RandomCharacters characters = new RandomCharacters(seed);
        for (int round = 0; round < ROUNDS; round++) {
            final String archetypeId = characters.id();
            final CharacterContent archetype = withAspects(characters.character("arch" + round), Optional.empty(),
                    aspects(random));
            final CharacterContent character = withAspects(characters.character("c" + round),
                    Optional.of(new ArchetypeRef(DocumentRef.of(archetypeId))), aspects(random));
            final String when = "seed " + seed + " round " + round;

            for (final CharacterContent content : List.of(archetype, character)) {
                final JsonNode stored = CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content)
                        .result().orElseThrow();
                assertSame(when + " written", content.aspects(), stored.get("aspects"));
                final CharacterContent read = CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, stored)
                        .result().orElseThrow();
                assertSame(when + " read", content.aspects(), read.aspects());

                final JsonNode migrated = CharacterData.relationKindKeys(
                        new Dynamic<>(JsonNodeOps.INSTANCE, stored.deepCopy())).value();
                assertThat(text(migrated.get("aspects"))).as(when + " migrated")
                        .isEqualTo(text(stored.get("aspects")));
            }

            final Resolution resolution = Inheritance.resolve(characters.id(), character,
                    Archetypes.of(Map.of(archetypeId, archetype)));
            final Map<PayloadType, ContributedPayload> expected = new LinkedHashMap<>();
            for (final ContributedPayload own : character.aspects()) {
                expected.put(own.type(), own);
            }
            for (final ContributedPayload inherited : archetype.aspects()) {
                expected.putIfAbsent(inherited.type(), inherited);
            }
            assertThat(resolution.aspects()).as(when + " resolved types").hasSameSizeAs(expected.values());
            for (final ContributedPayload resolved : resolution.aspects()) {
                final ContributedPayload source = expected.get(resolved.type());
                assertThat(source).as(when + " resolved " + resolved.type()).isNotNull();
                assertThat(resolved.version()).isEqualTo(source.version());
                assertThat(text(resolved.data())).as(when + " resolved data").isEqualTo(text(source.data()));
            }
        }
    }

    /**
     * Returns a character with other aspects and archetype.
     *
     * @param content  the character
     * @param inherits the archetype, or empty
     * @param aspects  the aspects
     * @return the changed character
     */
    @NotNull
    private static CharacterContent withAspects(@NotNull final CharacterContent content,
                                                @NotNull final Optional<ArchetypeRef> inherits,
                                                @NotNull final List<ContributedPayload> aspects) {
        return new CharacterContent(content.key(), content.formerKeys(), inherits, content.values(), aspects,
                content.fields(), content.instanceLimit());
    }

    /**
     * Makes random aspects of absent modules, each type at most once.
     *
     * @param random the source of chance
     * @return the aspects
     */
    @NotNull
    private static List<ContributedPayload> aspects(@NotNull final Random random) {
        final List<ContributedPayload> aspects = new ArrayList<>();
        for (final PayloadType type : TYPES) {
            if (random.nextBoolean()) {
                aspects.add(new ContributedPayload(type, new DataVersion(1 + random.nextInt(5)),
                        object(random, 0)));
            }
        }
        return aspects;
    }

    /**
     * Makes a random JSON object, nested a few levels.
     *
     * @param random the source of chance
     * @param depth  the depth so far
     * @return the object
     */
    @NotNull
    private static ObjectNode object(@NotNull final Random random, final int depth) {
        final ObjectNode object = NODES.objectNode();
        final int size = random.nextInt(5);
        for (int i = 0; i < size; i++) {
            object.set(List.of("a", "Ä b", "$payload", "kind", "z" + i, "values").get(random.nextInt(6)) + i,
                    value(random, depth + 1));
        }
        return object;
    }

    /**
     * Makes a random JSON value.
     *
     * @param random the source of chance
     * @param depth  the depth so far
     * @return the value
     */
    @NotNull
    private static JsonNode value(@NotNull final Random random, final int depth) {
        final int pick = depth > 3 ? random.nextInt(5) : random.nextInt(7);
        return switch (pick) {
            case 0 -> NODES.stringNode(List.of("FRIEND", "", "🙂 smile", "line\nbreak", "\"quoted\"")
                    .get(random.nextInt(5)));
            case 1 -> NODES.numberNode(random.nextInt());
            case 2 -> NODES.numberNode(random.nextLong());
            case 3 -> NODES.booleanNode(random.nextBoolean());
            case 4 -> NODES.nullNode();
            case 5 -> {
                final ArrayNode array = NODES.arrayNode();
                for (int i = random.nextInt(4); i > 0; i--) {
                    array.add(value(random, depth + 1));
                }
                yield array;
            }
            default -> object(random, depth);
        };
    }

    /**
     * Checks that aspects are written as the given payloads, byte for byte.
     *
     * @param when     the step, for the message
     * @param expected the payloads
     * @param actual   the written aspects
     */
    private static void assertSame(@NotNull final String when, @NotNull final List<ContributedPayload> expected,
                                   @NotNull final JsonNode actual) {
        assertThat(actual.size()).as(when).isEqualTo(expected.size());
        for (int i = 0; i < expected.size(); i++) {
            final JsonNode written = actual.get(i);
            final String data = text(expected.get(i).data());
            assertThat(contains(written, data)).as("%s: aspect %d keeps %s in %s", when, i, data, written).isTrue();
        }
    }

    /**
     * Checks that read aspects equal the given payloads, byte for byte.
     *
     * @param when     the step, for the message
     * @param expected the payloads
     * @param actual   the read payloads
     */
    private static void assertSame(@NotNull final String when, @NotNull final List<ContributedPayload> expected,
                                   @NotNull final List<ContributedPayload> actual) {
        assertThat(actual).as(when).hasSameSizeAs(expected);
        for (int i = 0; i < expected.size(); i++) {
            assertThat(actual.get(i).type()).as(when).isEqualTo(expected.get(i).type());
            assertThat(actual.get(i).version()).as(when).isEqualTo(expected.get(i).version());
            assertThat(text(actual.get(i).data())).as(when).isEqualTo(text(expected.get(i).data()));
        }
    }

    /**
     * Tells whether a written aspect holds the data somewhere as a value, byte for byte.
     *
     * @param written the written aspect
     * @param data    the data's text
     * @return whether it holds it
     */
    private static boolean contains(@NotNull final JsonNode written, @NotNull final String data) {
        if (text(written).equals(data)) {
            return true;
        }
        for (final JsonNode child : written.values()) {
            if (contains(child, data)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Writes JSON in one fixed form.
     *
     * @param node the JSON
     * @return its text
     */
    @NotNull
    private static String text(@NotNull final JsonNode node) {
        return MAPPER.writeValueAsString(node);
    }
}
