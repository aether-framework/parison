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
package de.splatgames.parison.story.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.arc.StoryRole;
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.point.FlagMeaning;
import de.splatgames.parison.story.api.point.FlagUse;
import de.splatgames.parison.story.api.point.Note;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.point.PointPerson;
import de.splatgames.parison.story.api.point.PointTarget;
import de.splatgames.parison.story.api.point.PointThread;
import de.splatgames.parison.story.api.story.SlotState;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StorySlot;
import de.splatgames.parison.story.api.story.StoryThread;
import de.splatgames.parison.world.api.declaration.FlagRef;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.assertj.core.groups.Tuple;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that stored stories, points and arcs lose nothing on a read and a write, and what their records refuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StoryRecordsTest {

    /**
     * Reads and writes JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * A stable id.
     */
    @NotNull
    private static final String FLAG = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e11";

    /**
     * Texts that are awkward to store: empty, spaces, line breaks, a surrogate pair, a combining mark, a BOM, Markdown.
     */
    @NotNull
    private static final List<String> TEXTS = List.of("", " ", "a\r\nb\rc\n", "🐉 dragon", "é", "﻿x",
            "# *not* a [heading](x)", "\"quoted\\\"", "物語");

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random stories, points and arcs with unknown fields and kinds are the same after storing and loading")
    void roundTrip(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 20; round++) {
            same(StoryContent.CODEC, story(random));
            same(PointContent.CODEC, point(random));
            same(ArcContent.CODEC, arc(random));
        }
    }

    @Test
    @DisplayName("unknown fields at every depth and unknown kinds are written back exactly as they were stored")
    void keepsTheUnknown() {
        unchanged(StoryContent.CODEC, """
                {"logline":"l","setting":"","ending":"bittersweet","shape":"three-acts","threads":[
                {"id":"t","name":"n","color":"teal","question":"q","icon":{"a":[1,null]}}],"slots":[
                {"id":"s","shapeSlot":"three-acts-no-return","answer":"a","state":"in-review","by":7}],
                "answers":{"who":"me"},"kept":"odd","fields":{"x":null},"none":null}""");
        unchanged(PointContent.CODEC, """
                {"title":"t","summary":"s","slotId":"","rank":"V","threads":[{"id":"t","weight":2}],
                "people":[{"id":"p","character":{"character":{"document":"c"}},"part":"hero"}],
                "flags":[{"id":"f","flag":{"world":{"document":"w"},"flag":"019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e11"},
                "meaning":"clears","since":"0.2"}],"state":"cut","notes":[{"id":"n","text":"x","by":"me"}],
                "serves":[{"id":"d","target":{"document":"q"},"how":"partly"}],"place":{"map":"m"}}""");
        unchanged(ArcContent.CODEC, """
                {"character":{"character":{"document":"c"}},"role":"mentor","want":"","lack":"","flaw":"",
                "matters":"","voice":"","change":"","fear":"dark"}""");
    }

    @Test
    @DisplayName("a reference keeps its unknown fields until another one takes its place")
    void keepsTheUnknownInReferences() {
        final String person = """
                {"id":"p","character":{"character":{"document":"mira","label":"x"},"mood":["sad"]},"later":1}""";
        unchanged(PointPerson.CODEC, person);
        unchanged(FlagUse.CODEC, """
                {"id":"f","flag":{"world":{"document":"w","label":"x"},"flag":"%s","when":null},"meaning":"sets"}"""
                .formatted(FLAG));
        unchanged(PointTarget.CODEC, """
                {"id":"t","target":{"document":"scene","part":{"line":3}}}""");
        unchanged(ArcContent.CODEC, """
                {"character":{"character":{"document":"mira"},"mood":"sad"},"role":"lead","want":"","lack":"",\
                "flaw":"","matters":"","voice":"","change":""}""");

        final PointPerson read = PointPerson.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(person)).result()
                .orElseThrow();
        final PointPerson other = new PointPerson("p", CharacterRef.of("juno"), read.kept());
        assertThat(PointPerson.CODEC.encodeStart(JsonNodeOps.INSTANCE, other).result().orElseThrow())
                .isEqualTo(JSON.readTree("""
                        {"id":"p","character":{"character":{"document":"juno"}},"later":1}"""));
        assertThat(References.find(PointPerson.CODEC, JSON.readTree(person)).result().orElseThrow())
                .as("the kept fields hide no reference and add none")
                .isEqualTo(References.find(PointPerson.CODEC, JSON.readTree("""
                        {"id":"p","character":{"character":{"document":"mira"}}}""")).result().orElseThrow())
                .isNotEmpty();
    }

    @Test
    @DisplayName("the characters, flags and documents a point names are found as references")
    void marksReferences() {
        final PointContent point = new PointContent("", "", "", "V", List.of(),
                List.of(new PointPerson("p", CharacterRef.of("mira"), KeptFields.NONE)),
                List.of(new FlagUse("f", FlagRef.of("world", FLAG), FlagMeaning.SETS, KeptFields.NONE)),
                Agreement.IDEA, List.of(),
                List.of(new PointTarget("d", DocumentRef.of("scene"), KeptFields.NONE)), kept("later", "x"));
        assertThat(References.find(PointContent.CODEC, encode(PointContent.CODEC, point)).result().orElseThrow())
                .extracting(FoundReference::kind, FoundReference::target)
                .contains(Tuple.tuple("core.npc/character", "mira"),
                        Tuple.tuple("core.world/flag", "world#" + FLAG))
                .anySatisfy(found -> assertThat(found.toList()).contains("scene"));
        final ArcContent arc = new ArcContent(Optional.of(CharacterRef.of("mira")), StoryRole.LEAD, "", "", "", "", "",
                "", KeptFields.NONE);
        assertThat(References.find(ArcContent.CODEC, encode(ArcContent.CODEC, arc)).result().orElseThrow())
                .extracting(FoundReference::target).contains("mira");
    }

    @Test
    @DisplayName("a text at the limit is stored whole, one character more is refused and never cut")
    void limitsRefuse() {
        final String most = "x".repeat(100_000);
        same(Note.CODEC, new Note("n", most, KeptFields.NONE));
        assertThatThrownBy(() -> new Note("n", most + "x", KeptFields.NONE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("100000");
        final JsonNode stored = JSON.createObjectNode().put("id", "n").put("text", most + "x");
        assertThat(Note.CODEC.parse(JsonNodeOps.INSTANCE, stored).error()).isPresent();
        assertThat(notes(10_000).notes()).hasSize(10_000);
        assertThatThrownBy(() -> notes(10_001)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("elements need distinct ids, but two entries may name the same character, flag or shape slot")
    void distinctIds() {
        assertThatThrownBy(() -> new StoryContent("", "", "", "", List.of(thread("a"), thread("a")), List.of(),
                Map.of(), KeptFields.NONE)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("a");
        final List<StorySlot> twins = List.of(slot("a"), slot("b"));
        assertThat(new StoryContent("", "", "", "", List.of(), twins, Map.of(), KeptFields.NONE).slots())
                .isEqualTo(twins);
        final List<PointPerson> same = List.of(new PointPerson("a", CharacterRef.of("c"), KeptFields.NONE),
                new PointPerson("b", CharacterRef.of("c"), KeptFields.NONE));
        assertThat(new PointContent("", "", "", "V", List.of(), same, List.of(), Agreement.IDEA, List.of(), List.of(),
                KeptFields.NONE).people()).isEqualTo(same);
        assertThatThrownBy(() -> thread(" ")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "a0", "a b", "ä", "-"})
    @DisplayName("a rank without room before or after it, or with other characters, is refused")
    void refusesRanks(@NotNull final String rank) {
        assertThatThrownBy(() -> new PointContent("", "", "", rank, List.of(), List.of(), List.of(), Agreement.IDEA,
                List.of(), List.of(), KeptFields.NONE)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a kept field never replaces a known one, and changing a returned value changes nothing")
    void keptFieldsAreSafe() {
        final Note note = new Note("n", "mine", kept("text", "theirs"));
        assertThat(Note.CODEC.encodeStart(JsonNodeOps.INSTANCE, note).error()).isPresent();
        final KeptFields fields = new KeptFields(Map.of("a", JSON.createObjectNode().put("b", 1)));
        ((ObjectNode) fields.fields().get("a")).put("b", 2);
        assertThat(fields.fields().get("a").get("b").intValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("what is no object, or lacks a text, is refused with a message")
    void refusesBroken() {
        for (final String text : List.of("[]", "{}", "{\"id\":\"n\"}", "{\"id\":7,\"text\":\"\"}",
                "{\"id\":\"\",\"text\":\"\"}")) {
            assertThat(Note.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(text)).error()).as(text).isPresent();
        }
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(10, LongStream.range(1, 201).toArray());
    }

    /**
     * Checks that a value is the same after a way through JSON text, and its stored form too.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param value the value
     */
    private static <A> void same(@NotNull final Codec<A> codec, @NotNull final A value) {
        final JsonNode stored = JSON.readTree(JSON.writeValueAsString(encode(codec, value)));
        final A loaded = codec.parse(JsonNodeOps.INSTANCE, stored).result().orElseThrow();
        assertThat(loaded).isEqualTo(value);
        assertThat(encode(codec, loaded)).isEqualTo(stored);
    }

    /**
     * Checks that stored JSON is the same after a read and a write.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param text  the JSON
     */
    private static <A> void unchanged(@NotNull final Codec<A> codec, @NotNull final String text) {
        final JsonNode stored = JSON.readTree(text);
        final var read = codec.parse(JsonNodeOps.INSTANCE, stored);
        assertThat(read.error()).isEmpty();
        assertThat(encode(codec, read.result().orElseThrow())).isEqualTo(JSON.readTree(text));
    }

    /**
     * Encodes a value.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param value the value
     * @return the JSON
     */
    @NotNull
    private static <A> JsonNode encode(@NotNull final Codec<A> codec, @NotNull final A value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).result().orElseThrow();
    }

    /**
     * Makes one kept field.
     *
     * @param name  the field's name
     * @param value its value
     * @return the field
     */
    @NotNull
    private static KeptFields kept(@NotNull final String name, @NotNull final String value) {
        return new KeptFields(Map.of(name, JsonNodeFactory.instance.stringNode(value)));
    }

    /**
     * Makes a thread.
     *
     * @param id the id
     * @return the thread
     */
    @NotNull
    private static StoryThread thread(@NotNull final String id) {
        return new StoryThread(id, "", "", "", KeptFields.NONE);
    }

    /**
     * Makes a slot of one and the same shape slot.
     *
     * @param id the id
     * @return the slot
     */
    @NotNull
    private static StorySlot slot(@NotNull final String id) {
        return new StorySlot(id, "three-acts-no-return", "answer " + id, SlotState.FILLED, KeptFields.NONE);
    }

    /**
     * Makes a point with notes.
     *
     * @param count how many
     * @return the point
     */
    @NotNull
    private static PointContent notes(final int count) {
        return new PointContent("", "", "", "V", List.of(), List.of(), List.of(), Agreement.IDEA,
                IntStream.range(0, count).mapToObj(index -> new Note("n" + index, "", KeptFields.NONE)).toList(),
                List.of(), KeptFields.NONE);
    }

    /**
     * Picks a text.
     *
     * @param random the source
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final Random random) {
        return TEXTS.get(random.nextInt(TEXTS.size()));
    }

    /**
     * Makes no or one unknown field.
     *
     * @param random the source
     * @return the field
     */
    @NotNull
    private static KeptFields some(@NotNull final Random random) {
        return random.nextBoolean() ? KeptFields.NONE : kept(random.nextBoolean() ? "kept" : "later", text(random));
    }

    /**
     * Makes a list of up to three elements.
     *
     * @param <A>    the element type
     * @param random the source
     * @param make   makes the element of an index
     * @return the list
     */
    @NotNull
    private static <A> List<A> list(@NotNull final Random random, @NotNull final IntFunction<A> make) {
        return new ArrayList<>(IntStream.range(0, random.nextInt(4)).mapToObj(make).toList());
    }

    /**
     * Makes a story.
     *
     * @param random the source
     * @return the story
     */
    @NotNull
    private static StoryContent story(@NotNull final Random random) {
        final Map<String, String> answers = new LinkedHashMap<>();
        list(random, index -> "question-" + index).forEach(key -> answers.put(key, text(random)));
        return new StoryContent(text(random), text(random), random.nextBoolean() ? "" : "new-ending", "",
                list(random, index -> new StoryThread("t" + index, text(random), "c", text(random), some(random))),
                list(random, index -> new StorySlot("s" + index, "a-b", text(random),
                        random.nextBoolean() ? SlotState.ASK_LATER : new SlotState("newer"), some(random))),
                answers, some(random));
    }

    /**
     * Makes a point.
     *
     * @param random the source
     * @return the point
     */
    @NotNull
    private static PointContent point(@NotNull final Random random) {
        return new PointContent(text(random), text(random), "", "a" + (1 + random.nextInt(9)),
                list(random, index -> new PointThread("t" + index, some(random))),
                list(random, index -> new PointPerson("p" + index, CharacterRef.of("c"), some(random))),
                list(random, index -> new FlagUse("f" + index, FlagRef.of("w", FLAG),
                        random.nextBoolean() ? FlagMeaning.NEEDS : new FlagMeaning("clears"), some(random))),
                random.nextBoolean() ? Agreement.AGREED : new Agreement("cut"),
                list(random, index -> new Note("n" + index, text(random), some(random))),
                list(random, index -> new PointTarget("d" + index, DocumentRef.of("x"), some(random))), some(random));
    }

    /**
     * Makes an arc.
     *
     * @param random the source
     * @return the arc
     */
    @NotNull
    private static ArcContent arc(@NotNull final Random random) {
        return new ArcContent(random.nextBoolean() ? Optional.empty() : Optional.of(CharacterRef.of("c")),
                random.nextBoolean() ? StoryRole.LEAD : new StoryRole("mentor"), text(random), text(random),
                text(random), text(random), text(random), text(random), some(random));
    }
}
