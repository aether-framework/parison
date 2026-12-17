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
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.format.CharacterJsonFormat;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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
 * Holds the canonical JSON format of characters and archetypes to its promise: what it writes reads back to the same
 * content, writing that again gives the same bytes, and the data of aspects whose module is not installed passes
 * through untouched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterJsonRoundTripTest {

    /**
     * Builds the JSON of aspect data.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Characters per seed.
     */
    private static final int ROUNDS = 30;

    /**
     * Aspect types of modules no test installs.
     */
    private static final List<PayloadType> ABSENT = List.of(
            PayloadType.of(ModuleId.of("acme.absent"), "mood"),
            PayloadType.of(ModuleId.of("other.gone"), "lore"));

    /**
     * The content a read starts from, which the files replace whole.
     */
    private static final CharacterContent BEFORE = new RandomCharacters(1).character("before");

    /**
     * The format of characters.
     */
    private static final CharacterJsonFormat CHARACTERS = new CharacterJsonFormat(NpcApi.CHARACTER);

    /**
     * The format of archetypes.
     */
    private static final CharacterJsonFormat ARCHETYPES = new CharacterJsonFormat(NpcApi.ARCHETYPE);

    /**
     * Returns the seeds of the round trip.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every generated character and archetype reads back equal, and writes again to the same bytes")
    void roundTrip(final long seed) {
        final Random random = new Random(seed);
        final RandomCharacters characters = new RandomCharacters(seed);
        for (int round = 0; round < ROUNDS; round++) {
            final CharacterContent generated = characters.character("c" + round);
            final CharacterContent content = new CharacterContent(generated.key(), formerKeys(random, round),
                    generated.inherits(), generated.values(), aspects(random, generated.aspects()),
                    generated.fields(), generated.instanceLimit());
            final String when = "seed " + seed + " round " + round;
            for (final CharacterJsonFormat format : List.of(CHARACTERS, ARCHETYPES)) {
                final FileSet files = format.write(content, FormatContext.empty());
                final CharacterContent read = format.read(files, BEFORE,
                        FormatContext.empty()).result().orElseThrow(() -> new AssertionError(when));

                assertThat(read).as(when).isEqualTo(content);
                assertThat(read.aspects()).as(when + " aspects").isEqualTo(content.aspects());
                for (int index = 0; index < content.aspects().size(); index++) {
                    assertThat(read.aspects().get(index).data().toString()).as(when + " aspect data")
                            .isEqualTo(content.aspects().get(index).data().toString());
                }
                assertThat(format.write(read, FormatContext.empty()).text(path(format))).as(when + " bytes")
                        .isEqualTo(files.text(path(format)));
                assertThat(format.readNew(files, BEFORE, FormatContext.empty())
                        .result()).as(when + " new").contains(content);
            }
        }
    }

    @Test
    @DisplayName("a fixed character is written exactly as its golden file")
    void golden() throws IOException {
        final RandomCharacters characters = new RandomCharacters(7);
        final CharacterContent generated = characters.character("mira");
        final CharacterContent content = new CharacterContent(generated.key(), List.of("mira_old"),
                Optional.of(new ArchetypeRef(DocumentRef.of("0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b"))),
                generated.values(), List.of(new ContributedPayload(ABSENT.getFirst(), new DataVersion(3),
                NODES.objectNode().put("z", 1).put("a", "Ä \"quoted\" </script>"))), generated.fields(),
                generated.instanceLimit());

        final String written = CHARACTERS.write(content, FormatContext.empty()).text("character.json");

        assertThat(written).isEqualTo(resource("/format/character.json"));
        assertThat(CHARACTERS.read(FileSet.builder().text("character.json", written).build(),
                BEFORE, FormatContext.empty()).result()).contains(content);
    }

    @Test
    @DisplayName("the files name the format, the type and the data version")
    void envelope() {
        final String written = CHARACTERS.write(new RandomCharacters(11).character("tom"), FormatContext.empty())
                .text("character.json");

        assertThat(written).startsWith("{\n  \"format\" : \"parison.character\",\n  \"formatVersion\" : 1,\n"
                + "  \"type\" : \"core.npc:character\",\n  \"dataVersion\" : " + CharacterData.CURRENT.getVersion()
                + ",\n  \"content\" : {").endsWith("}\n");
        assertThat(ARCHETYPES.write(new RandomCharacters(11).character("tom"), FormatContext.empty())
                .text("archetype.json")).contains("\"type\" : \"core.npc:archetype\"");
    }

    @Test
    @DisplayName("broken, foreign, newer and mistyped files are refused with an error, never an exception")
    void refusals() {
        final String good = CHARACTERS.write(new RandomCharacters(13).character("tom"), FormatContext.empty())
                .text("character.json");
        final int current = CharacterData.CURRENT.getVersion();
        final List<String> refused = new ArrayList<>(List.of(
                "{ not json",
                "",
                "[]",
                "null",
                good.replace("\"parison.character\"", "\"parison.map\""),
                good.replace("\"formatVersion\" : 1", "\"formatVersion\" : 2"),
                good.replace("\"dataVersion\" : " + current, "\"dataVersion\" : " + (current + 1)),
                good.replace("\"dataVersion\" : " + current, "\"dataVersion\" : \"two\""),
                good.replace("\"content\" : {", "\"contents\" : {"),
                good.replace("\"key\" : \"tom\"", "\"key\" : 7")));
        for (final String text : refused) {
            final DataResult<CharacterContent> result = CHARACTERS.read(FileSet.builder().text("character.json", text)
                    .build(), BEFORE, FormatContext.empty());
            assertThat(result.isError()).as(text).isTrue();
        }
        final DataResult<CharacterContent> archetype = CHARACTERS.read(FileSet.builder().text("character.json",
                good.replace("core.npc:character", "core.npc:archetype")).build(),
                BEFORE, FormatContext.empty());
        assertThat(archetype.isError()).as("an archetype read as a character").isTrue();
        assertThat(CHARACTERS.read(FileSet.builder().build(), BEFORE,
                FormatContext.empty()).isError()).as("no file").isTrue();
    }

    @Test
    @DisplayName("a file of an older data version is brought up to date while it is read")
    void migrates() {
        final String current = CHARACTERS.write(new RandomCharacters(17).character("tom"), FormatContext.empty())
                .text("character.json");
        final String older = current.replace("\"dataVersion\" : " + CharacterData.CURRENT.getVersion(),
                "\"dataVersion\" : 1");

        assertThat(CHARACTERS.read(FileSet.builder().text("character.json", older).build(),
                BEFORE, FormatContext.empty()).result()).isPresent();
    }

    /**
     * Returns the path a format writes.
     *
     * @param format the format
     * @return the path
     */
    @NotNull
    private static String path(@NotNull final CharacterJsonFormat format) {
        return format == CHARACTERS ? "character.json" : "archetype.json";
    }

    /**
     * Returns former keys, none in most rounds.
     *
     * @param random the source of chance
     * @param round  the round
     * @return the keys
     */
    @NotNull
    private static List<String> formerKeys(@NotNull final Random random, final int round) {
        return random.nextInt(3) == 0 ? List.of("old_c" + round, "older_c" + round) : List.of();
    }

    /**
     * Adds aspects of absent modules to the generated ones.
     *
     * @param random    the source of chance
     * @param generated the generated aspects
     * @return the aspects
     */
    @NotNull
    private static List<ContributedPayload> aspects(@NotNull final Random random,
                                                    @NotNull final List<ContributedPayload> generated) {
        final List<ContributedPayload> aspects = new ArrayList<>(generated);
        for (final PayloadType type : ABSENT) {
            if (random.nextBoolean()) {
                aspects.add(new ContributedPayload(type, new DataVersion(1 + random.nextInt(5)),
                        object(random, 0)));
            }
        }
        return aspects;
    }

    /**
     * Returns a random object with keys in no sorted order.
     *
     * @param random the source of chance
     * @param depth  how deep the object is nested
     * @return the object
     */
    @NotNull
    private static ObjectNode object(@NotNull final Random random, final int depth) {
        final ObjectNode object = NODES.objectNode();
        final int size = random.nextInt(5);
        for (int index = 0; index < size; index++) {
            object.set(List.of("z", "Ä b", "$payload", "kind", "a\"q", "values", "</script>").get(random.nextInt(7))
                    + index, value(random, depth + 1));
        }
        return object;
    }

    /**
     * Returns a random JSON value.
     *
     * @param random the source of chance
     * @param depth  how deep the value is nested
     * @return the value
     */
    @NotNull
    private static JsonNode value(@NotNull final Random random, final int depth) {
        return switch (depth > 3 ? random.nextInt(5) : random.nextInt(7)) {
            case 0 -> NODES.stringNode("text " + random.nextInt(100) + " é日\n\t\"");
            case 1 -> NODES.numberNode(random.nextInt());
            case 2 -> NODES.numberNode(random.nextInt(1000) / 8.0);
            case 3 -> NODES.booleanNode(random.nextBoolean());
            case 4 -> NODES.nullNode();
            case 5 -> NODES.arrayNode().add(value(random, depth + 1)).add(value(random, depth + 1));
            default -> object(random, depth);
        };
    }

    /**
     * Reads a test resource.
     *
     * @param name the resource's path
     * @return the text
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static String resource(@NotNull final String name) throws IOException {
        try (InputStream in = Objects.requireNonNull(CharacterJsonRoundTripTest.class.getResourceAsStream(name),
                name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
