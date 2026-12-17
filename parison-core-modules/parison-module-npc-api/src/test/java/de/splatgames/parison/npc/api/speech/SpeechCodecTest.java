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

package de.splatgames.parison.npc.api.speech;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.ExpressionRef;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the stored forms: what is read and written again is the same, what this version does not know is kept, and
 * what it knows and finds malformed is refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpeechCodecTest {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static final String STABLE_ID = StableIds.next();

    private static final List<String> IDS = List.of("player", "mira", STABLE_ID, "0", "a_b-c");

    @NotNull
    static LongStream seeds() {
        return Seeds.of(25, LongStream.range(1, 1001).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("what is stored is written again as it was read, with the fields and kinds nobody knows yet")
    void storedFormsSurvive(final long seed) {
        final Random random = new Random(seed);
        for (int step = 0; step < 40; step++) {
            survives(Participant.CODEC, participant(random));
            survives(Line.CODEC, line(random));
            survives(Choice.CODEC, choice(random));
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a changed copy keeps everything that was not changed")
    void changedCopiesKeepTheRest(final long seed) {
        final Random random = new Random(seed);
        for (int step = 0; step < 40; step++) {
            final ObjectNode line = line(random);
            assertThat(write(Line.CODEC, read(Line.CODEC, line).toBuilder().speaker("other").build()))
                    .isEqualTo(line.deepCopy().put("speaker", "other"));

            final ObjectNode choice = choice(random);
            final Choice read = read(Choice.CODEC, choice);
            assertThat(read.toBuilder().build()).isEqualTo(read);
            final List<Answer> changed = read.answers().stream()
                    .map(answer -> answer.toBuilder().effects(List.of(Effect.time(60))).build()).toList();
            for (final JsonNode answer : choice.get("answers")) {
                ((ObjectNode) answer).set("effects", JSON.readTree("[{\"set\":\"time\",\"minute\":60}]"));
            }
            assertThat(write(Choice.CODEC, read.toBuilder().answers(changed).build())).isEqualTo(choice);
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("damaged JSON is refused or kept, and never throws or changes")
    void damageIsRefusedOrKept(final long seed) {
        final Random random = new Random(seed);
        for (int step = 0; step < 40; step++) {
            refusedOrKept(Participant.CODEC, damaged(participant(random), random));
            refusedOrKept(Line.CODEC, damaged(line(random), random));
            refusedOrKept(Choice.CODEC, damaged(choice(random), random));
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "participant | []",
            "participant | {}",
            "participant | {\"id\":\"mira\"}",
            "participant | {\"who\":{\"player\":true}}",
            "participant | {\"id\":1,\"who\":{\"player\":true}}",
            "participant | {\"id\":\"Not an id\",\"who\":{\"player\":true}}",
            "participant | {\"id\":\"mira\",\"who\":{}}",
            "participant | {\"id\":\"mira\",\"who\":\"player\"}",
            "participant | {\"id\":\"mira\",\"who\":{\"player\":false}}",
            "participant | {\"id\":\"mira\",\"who\":{\"player\":true,\"extra\":\"A voice\"}}",
            "participant | {\"id\":\"mira\",\"who\":{\"extra\":\"\"}}",
            "participant | {\"id\":\"mira\",\"who\":{\"extra\":null}}",
            "participant | {\"id\":\"mira\",\"who\":{\"character\":\"mira\"}}",
            "line | \"Hello\"",
            "line | {\"speaker\":null}",
            "line | {\"speaker\":\"a.b\"}",
            "line | {\"expression\":\"happy\"}",
            "line | {\"voice\":{\"asset\":\"no file\"}}",
            "choice | []",
            "choice | {\"answers\":{}}",
            "choice | {\"answers\":[{}]}",
            "choice | {\"answers\":[{\"id\":\"yes\"},{\"id\":\"yes\"}]}",
            "choice | {\"answers\":[{\"id\":\"yes\",\"when\":{\"all\":1}}]}",
            "choice | {\"answers\":[{\"id\":\"yes\",\"effects\":{}}]}",
            "choice | {\"answers\":[{\"id\":\"yes\",\"effects\":[{\"set\":\"time\",\"minute\":-1}]}]}"})
    @DisplayName("a known field that is malformed is an error that says what is wrong")
    void refusesMalformed(@NotNull final String type, @NotNull final String json) {
        final Codec<?> codec = switch (type) {
            case "participant" -> Participant.CODEC;
            case "line" -> Line.CODEC;
            default -> Choice.CODEC;
        };
        assertThat(codec.parse(JsonNodeOps.INSTANCE, JSON.readTree(json)).error())
                .hasValueSatisfying(message -> assertThat(message).startsWith("Invalid " + type + ": "));
    }

    @Test
    @DisplayName("an answer given only once says so, and one that can be given again is stored as before")
    void onceIsOptional() {
        final Answer once = Answer.builder("ask").once(true).build();
        final var stored = Answer.CODEC.encodeStart(JsonNodeOps.INSTANCE, once).result().orElseThrow();

        assertThat(stored.get("once").booleanValue()).isTrue();
        assertThat(Answer.CODEC.parse(JsonNodeOps.INSTANCE, stored).result()).contains(once);
        assertThat(once.toBuilder().build()).isEqualTo(once).isNotEqualTo(Answer.builder("ask").build());
        assertThat(Answer.CODEC.encodeStart(JsonNodeOps.INSTANCE, Answer.builder("ask").build()).result()
                .orElseThrow().has("once")).isFalse();
    }

    @Test
    @DisplayName("what is left out has a meaning, and the meaning is left out again")
    void defaults() {
        final Line narration = read(Line.CODEC, JSON.readTree("{}"));
        final Choice unwritten = read(Choice.CODEC, JSON.readTree("{}"));
        final Answer answer = read(Answer.CODEC,
                JSON.readTree("{\"id\":\"yes\",\"when\":{\"all\":[]},\"effects\":[]}"));

        assertThat(narration).isEqualTo(Line.builder().build());
        assertThat(narration.speaker()).isEmpty();
        assertThat(unwritten.answers()).isEmpty();
        assertThat(answer.when()).isEqualTo(Condition.ALWAYS);
        assertThat(write(Answer.CODEC, answer)).isEqualTo(JSON.readTree("{\"id\":\"yes\"}"));
    }

    @Test
    @DisplayName("a condition too deep to be stored is an error, not an exception")
    void refusesWhatCannotBeStored() {
        Condition deep = Condition.ALWAYS;
        for (int level = 0; level < 100; level++) {
            deep = new Condition.Not(deep);
        }
        final Choice choice = Choice.builder().answers(List.of(Answer.builder("yes").when(deep).build())).build();
        final var encoded = Choice.CODEC.encodeStart(JsonNodeOps.INSTANCE, choice);

        assertThat(encoded.isError() || Choice.CODEC.parse(JsonNodeOps.INSTANCE, encoded.result().orElseThrow())
                .isError()).isTrue();
    }

    @Test
    @DisplayName("characters, expressions, recordings and flags are found as references, also beside unknown fields")
    void references() {
        final UUID voice = UUID.randomUUID();
        final ObjectNode someone = (ObjectNode) write(Participant.CODEC,
                Participant.character("mira", CharacterRef.of("character-1")));
        ((ObjectNode) someone.get("who")).put("later", 1);
        final Line line = Line.builder().speaker("mira").expression(ExpressionRef.of("cast-1", STABLE_ID))
                .voice(AssetRef.of(voice)).build();
        final Choice choice = Choice.builder().answers(List.of(Answer.builder("yes")
                .effects(List.of(Effect.flag(FlagRef.of("world-1", STABLE_ID), true))).build())).build();

        assertThat(targets(Participant.CODEC, someone)).contains("character-1");
        assertThat(targets(Line.CODEC, write(Line.CODEC, line))).contains("cast-1#" + STABLE_ID, voice.toString());
        assertThat(targets(Choice.CODEC, write(Choice.CODEC, choice))).contains("world-1#" + STABLE_ID);
    }

    @Test
    @DisplayName("a value read from JSON does not change with it")
    void ownsWhatItKeeps() {
        final ObjectNode json = (ObjectNode) JSON.readTree("{\"mood\":{\"deep\":1}}");
        final Line line = read(Line.CODEC, json);
        ((ObjectNode) json.get("mood")).put("deep", 2);
        ((ObjectNode) Line.CODEC.encodeStart(JsonNodeOps.INSTANCE, line).result().orElseThrow().get("mood"))
                .put("deep", 3);

        assertThat(write(Line.CODEC, line)).isEqualTo(JSON.readTree("{\"mood\":{\"deep\":1}}"));
    }

    @Test
    @DisplayName("a text slot holds what was said and refuses a name or a limit no text can have")
    void textSlots() {
        final TextSlot slot = TextSlot.builder("answer." + STABLE_ID).speaker("mira").maxLength(60)
                .context("An answer").build();

        assertThat(slot.name()).isEqualTo("answer." + STABLE_ID);
        assertThat(slot.speaker()).contains("mira");
        assertThat(slot.maxLength()).hasValue(60);
        assertThat(slot.context()).contains("An answer");
        assertThat(slot).isEqualTo(TextSlot.builder("answer." + STABLE_ID).speaker("mira").maxLength(60)
                .context("An answer").build()).isNotEqualTo(TextSlot.builder("text").build());
        assertThat(TextSlot.builder("a".repeat(80)).build().maxLength()).isEmpty();
        for (final String name : List.of("", ".", "a.", "a..b", "Text", "a b", "a".repeat(81))) {
            assertThatIllegalArgumentException().isThrownBy(() -> TextSlot.builder(name));
        }
        assertThatIllegalArgumentException().isThrownBy(() -> TextSlot.builder("text").maxLength(0));
        assertThatIllegalArgumentException().isThrownBy(() -> TextSlot.builder("text").maxLength(10_001));
        assertThatIllegalArgumentException().isThrownBy(() -> TextSlot.builder("text").context(" "));
    }

    @Test
    @DisplayName("participants and answers have ids of one form, refused with whose id it is")
    void idsHaveOneForm() {
        for (final String id : List.of("0", "a".repeat(36), STABLE_ID, "a_b-c")) {
            assertThat(PartId.isValid(id)).isTrue();
            assertThat(PartId.require(id, "a node")).isEqualTo(id);
            assertThat(Answer.builder(id).build().id()).isEqualTo(id);
        }
        assertThat(PartId.isValid(null)).isFalse();
        for (final String id : List.of("", "a".repeat(37), "Yes", "a.b", "-a", "a b", "a\n")) {
            assertThat(PartId.isValid(id)).isFalse();
            assertThatIllegalArgumentException().isThrownBy(() -> Answer.builder(id))
                    .withMessageStartingWith("The id of an answer has 1 to 36 ")
                    .withMessageEndingWith("\"" + id + "\"");
            assertThat(Answer.CODEC.parse(JsonNodeOps.INSTANCE, JSON.createObjectNode().put("id", id)).error())
                    .hasValueSatisfying(error -> assertThat(error).contains("The id of an answer "));
            assertThatIllegalArgumentException().isThrownBy(
                    () -> Participant.character(id, CharacterRef.of("character-1")))
                    .withMessageStartingWith("The id of a participant ");
            assertThatIllegalArgumentException().isThrownBy(() -> Line.builder().speaker(id))
                    .withMessageStartingWith("The id of the participant who speaks ");
        }
    }

    private static <A> void survives(@NotNull final Codec<A> codec, @NotNull final JsonNode json) {
        final A value = read(codec, json);
        assertThat(write(codec, value)).isEqualTo(json);
        assertThat(read(codec, write(codec, value))).isEqualTo(value).hasSameHashCodeAs(value);
    }

    private static <A> void refusedOrKept(@NotNull final Codec<A> codec, @NotNull final JsonNode json) {
        final var result = codec.parse(JsonNodeOps.INSTANCE, json);
        if (!result.isError()) {
            final A value = result.result().orElseThrow();
            assertThat(read(codec, write(codec, value))).isEqualTo(value);
            json.propertyNames().forEach(name -> assertThat(write(codec, value).has(name)).as(name).isTrue());
        }
    }

    @NotNull
    private static <A> A read(@NotNull final Codec<A> codec, @NotNull final JsonNode json) {
        final var result = codec.parse(JsonNodeOps.INSTANCE, json);
        assertThat(result.error()).as("%s", json).isEmpty();
        return result.result().orElseThrow();
    }

    @NotNull
    private static <A> JsonNode write(@NotNull final Codec<A> codec, @NotNull final A value) {
        return JSON.readTree(codec.encodeStart(JsonNodeOps.INSTANCE, value).result().orElseThrow().toString());
    }

    @NotNull
    private static <A> List<String> targets(@NotNull final Codec<A> codec, @NotNull final JsonNode json) {
        return References.find(codec, json).result().orElseThrow().stream().map(FoundReference::target).toList();
    }

    @NotNull
    private static ObjectNode participant(@NotNull final Random random) {
        final ObjectNode who = object();
        switch (random.nextInt(4)) {
            case 0 -> who.putObject("character").put("document", "character-" + random.nextInt(3));
            case 1 -> who.put("player", true);
            case 2 -> who.put("extra", "A voice " + random.nextInt(3));
            default -> who.putObject("crowd").put("size", random.nextInt(9));
        }
        final ObjectNode node = object().put("id", id(random));
        node.set("who", later(who, random));
        return later(node, random);
    }

    @NotNull
    private static ObjectNode line(@NotNull final Random random) {
        final ObjectNode node = object();
        if (random.nextBoolean()) {
            node.put("speaker", id(random));
        }
        if (random.nextBoolean()) {
            final ObjectNode expression = node.putObject("expression");
            expression.putObject("cast").put("document", "cast-1");
            expression.put("expression", STABLE_ID);
        }
        if (random.nextBoolean()) {
            final ObjectNode voice = node.putObject("voice");
            voice.put("asset", new UUID(random.nextLong(), random.nextLong()).toString());
            if (random.nextBoolean()) {
                voice.put("revision", 1 + random.nextInt(9));
            }
        }
        return later(node, random);
    }

    @NotNull
    private static ObjectNode choice(@NotNull final Random random) {
        final ObjectNode node = object();
        final ArrayNode answers = node.putArray("answers");
        final List<String> ids = new ArrayList<>(IDS);
        for (int count = random.nextInt(ids.size() + 1); count > 0; count--) {
            final ObjectNode answer = answers.addObject().put("id", ids.remove(random.nextInt(ids.size())));
            if (random.nextBoolean()) {
                answer.set("when", JSON.readTree("{\"not\":{\"all\":[]}}"));
            }
            if (random.nextBoolean()) {
                final ArrayNode effects = answer.putArray("effects");
                effects.add(random.nextBoolean() ? JSON.readTree("{\"set\":\"time\",\"minute\":90}")
                        : JSON.readTree("{\"set\":\"acme-later\",\"what\":[1,{\"deep\":null}]}"));
            }
            later(answer, random);
        }
        return later(node, random);
    }

    @NotNull
    private static ObjectNode later(@NotNull final ObjectNode node, @NotNull final Random random) {
        if (random.nextInt(3) == 0) {
            node.put("recipient", id(random));
        }
        if (random.nextInt(3) == 0) {
            node.putObject("later").putArray("deep").add(random.nextInt()).addNull();
        }
        return node;
    }

    @NotNull
    private static ObjectNode damaged(@NotNull final ObjectNode node, @NotNull final Random random) {
        ObjectNode target = node;
        while (true) {
            final List<String> names = new ArrayList<>(target.propertyNames());
            if (names.isEmpty()) {
                return node;
            }
            final String name = names.get(random.nextInt(names.size()));
            if (target.get(name) instanceof final ObjectNode inner && random.nextBoolean()) {
                target = inner;
                continue;
            }
            switch (random.nextInt(5)) {
                case 0 -> target.remove(name);
                case 1 -> target.putNull(name);
                case 2 -> target.put(name, random.nextInt(3));
                case 3 -> target.put(name, "Not an id");
                default -> target.putArray(name).add(true);
            }
            return node;
        }
    }

    @NotNull
    private static String id(@NotNull final Random random) {
        return IDS.get(random.nextInt(IDS.size()));
    }

    @NotNull
    private static ObjectNode object() {
        return JsonNodeFactory.instance.objectNode();
    }
}
