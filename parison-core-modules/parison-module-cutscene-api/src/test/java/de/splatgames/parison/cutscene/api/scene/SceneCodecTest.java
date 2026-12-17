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

package de.splatgames.parison.cutscene.api.scene;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.End;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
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
import tools.jackson.databind.node.ObjectNode;

/**
 * What a scene stores survives a read and a write, whoever wrote it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneCodecTest {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static final String ID = "019b0000-0000-7000-8000-000000000001";

    @NotNull
    static LongStream seeds() {
        return Seeds.of(25, LongStream.range(1, 1001).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("what is stored is written again as it was read, with fields, steps and spots nobody knows yet")
    void storedFormsSurvive(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 30; round++) {
            survives(Spot.CODEC, spot(random));
            survives(CastStart.CODEC, castStart(random));
            survives(StepStart.CODEC, stepStart(random, List.of("s1", "s2")));
            survives(SceneTrigger.CODEC, trigger(random));
            survives(Walk.CODEC, walk(random));
            survives(Changes.CODEC, changes(random));
            survives(Scene.CODEC, scene(random));
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a changed scene keeps everything that was not changed")
    void changedCopiesKeepTheRest(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 30; round++) {
            final ObjectNode json = scene(random);
            final Scene read = read(Scene.CODEC, json);
            assertThat(read.toBuilder().build()).isEqualTo(read).hasSameHashCodeAs(read);

            final ObjectNode expected = json.deepCopy().put("key", "renamed");
            for (final JsonNode step : expected.path("steps")) {
                ((ObjectNode) step).put("note", "changed");
            }
            for (final JsonNode member : expected.path("cast")) {
                ((ObjectNode) member).put("look", "winter");
            }
            final Scene changed = read.toBuilder().key("renamed")
                    .steps(read.steps().stream().map(step -> step.toBuilder().note("changed").build()).toList())
                    .cast(read.cast().stream().map(member -> member.look("winter")).toList()).build();
            assertThat(write(Scene.CODEC, changed)).isEqualTo(expected);
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a damaged scene is refused or kept to the last field, also after a change elsewhere")
    void damageIsRefusedOrKept(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 60; round++) {
            final ObjectNode json = damaged(scene(random), random);
            final var result = Scene.CODEC.parse(JsonNodeOps.INSTANCE, json);
            if (result.isError()) {
                continue;
            }
            final Scene scene = result.result().orElseThrow();
            final JsonNode written = write(Scene.CODEC, scene);
            assertThat(read(Scene.CODEC, written)).isEqualTo(scene);
            kept(json, written, "");
            kept(json.deepCopy().put("depth", "bridge"),
                    write(Scene.CODEC, scene.toBuilder().depth("bridge").build()), "");
        }
    }

    @Test
    @DisplayName("a step of an unknown kind is kept and can be moved")
    void unknownStepIsKept() {
        final ObjectNode json = object("""
                {"id":"s1","step":{"$payload":"other.module:dance","version":7,"data":{"who":"mira","turns":[1,2]}},
                "music":{"file":"waltz"}}""");
        final SceneStep step = read(SceneStep.CODEC, json);
        assertThat(step.payload().orElseThrow().type().id()).isEqualTo("other.module:dance");
        assertThat(step.unknownFields()).containsExactly("music");
        assertThat(CoreSteps.WALK.read(step.payload().orElseThrow())).isEmpty();
        final JsonNode moved = write(SceneStep.CODEC, step.toBuilder().start(StepStart.after("s0")).build());
        json.putObject("start").put("after", "s0");
        assertThat(moved).isEqualTo(json);
    }

    @Test
    @DisplayName("a field that cannot be read counts as absent, is named and is written as it was")
    void unreadFieldsAreNamed() {
        final ObjectNode json = object("""
                {"key":"meeting","skippable":"maybe","trigger":{"kind":"enter","place":{"at":"moon"}},
                "cast":[{"id":"mira","who":{"player":true},"from":{"at":"moon"},"after":"flies"}],
                "steps":[{"id":"s1","length":-4,"start":{"with":"a","after":"b"}}]}""");
        final Scene scene = read(Scene.CODEC, json);
        assertThat(scene.isSkippable()).isTrue();
        assertThat(scene.trigger()).isEqualTo(SceneTrigger.named());
        assertThat(scene.unreadFields()).containsExactlyInAnyOrder("skippable", "trigger");
        assertThat(scene.cast().getFirst().from()).isEmpty();
        assertThat(scene.cast().getFirst().goesBack()).isFalse();
        assertThat(scene.cast().getFirst().unreadFields()).containsExactlyInAnyOrder("from", "after");
        assertThat(scene.steps().getFirst().length()).isEmpty();
        assertThat(scene.steps().getFirst().start()).isEqualTo(StepStart.IN_TURN);
        assertThat(scene.steps().getFirst().unreadFields()).containsExactlyInAnyOrder("length", "start");
        assertThat(write(Scene.CODEC, scene)).isEqualTo(json);
    }

    @Test
    @DisplayName("setting a field anew replaces what could not be read")
    void newValueReplacesUnread() {
        final Scene scene = read(Scene.CODEC, object("{\"key\":\"meeting\",\"skippable\":\"maybe\"}"));
        assertThat(write(Scene.CODEC, scene.toBuilder().skippable(true).build()))
                .isEqualTo(object("{\"key\":\"meeting\"}"));
    }

    @Test
    @DisplayName("start, look and afterward of a cast member never end up in the participant")
    void participantHoldsOnlyItsOwn() {
        final ObjectNode json = object("""
                {"id":"mira","who":{"player":true},"from":{"schedule":true},"look":"winter","after":"back",
                "hat":"red"}""");
        final CastMember member = read(CastMember.CODEC, json);
        assertThat(member.participant().orElseThrow().unknownFields()).isEmpty();
        assertThat(member.unknownFields()).containsExactly("hat");
        assertThat(write(CastMember.CODEC, member.from(null).look(null).goesBack(false)))
                .isEqualTo(object("{\"id\":\"mira\",\"who\":{\"player\":true},\"hat\":\"red\"}"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "{\"steps\":[{\"note\":\"a\"}]} | steps",
            "{\"steps\":[{\"id\":\"a\"},{\"id\":\"a\"}]} | Two steps have the id \"a\"",
            "{\"cast\":[{\"id\":\"\"}]} | cast",
            "{\"cast\":[{\"id\":\"a\"},{\"id\":\"a\"}]} | Two cast members have the id \"a\"",
            "{\"steps\":[{\"id\":\"a\"},{\"id\":\"Walk in\"}]} | \"steps\" 2: "
                    + "Invalid step: The id of a step has 1 to 36 ",
            "{\"steps\":[{\"id\":\"a.b\"}]} | unlike \"a.b\"",
            "{\"steps\":[{\"id\":\"-a\"}]} | unlike \"-a\"",
            "{\"cast\":[{\"id\":\"Mira\"}]} | \"cast\" 1: Invalid cast member: The id of a cast member has 1 to 36 ",
            "{\"steps\":[{\"id\":\"a\",\"step\":{\"$payload\":\"core.cutscene:choice\",\"version\":1,\"data\":"
                    + "{\"answers\":[{\"id\":\"yes\"},{\"id\":\"No!\"}]}}}]} | \"steps\" 1: "
                    + "Invalid step: The id of an answer ",
            "[] | an object is expected"
    })
    @DisplayName("a scene whose steps, cast or answers cannot be told apart is refused, and the message says where")
    void ambiguousIdsAreRefused(@NotNull final String json, @NotNull final String message) {
        assertThatIllegalArgumentException().isThrownBy(() -> read(Scene.CODEC, JSON.readTree(json)))
                .withMessageContaining(message);
    }

    @Test
    @DisplayName("an id has at most 36 characters, in a builder as in the stored form")
    void idsAreShort() {
        final SceneStep.Builder longest = SceneStep.builder("a".repeat(36), CoreSteps.END.step(new End()));
        assertThat(read(SceneStep.CODEC, write(SceneStep.CODEC, longest.build())).id()).hasSize(36);
        for (final String id : List.of("", " ", "a".repeat(37), "Walk", "a.b", "a b", "_a", "\u00e4")) {
            assertThatIllegalArgumentException().isThrownBy(
                    () -> SceneStep.builder(id, CoreSteps.END.step(new End()))).withMessageContaining("a step");
            final ObjectNode stored = (ObjectNode) write(SceneStep.CODEC, longest.build());
            assertThatIllegalArgumentException().isThrownBy(() -> read(SceneStep.CODEC, stored.put("id", id)))
                    .withMessageContaining("a step");
        }
    }

    @Test
    @DisplayName("a builder refuses two steps with the same id")
    void builderRefusesDuplicates() {
        final SceneStep step = SceneStep.builder("a", CoreSteps.WALK.step(Walk.of("mira", Spot.near("tom")))).build();
        assertThatIllegalArgumentException().isThrownBy(() -> Scene.builder("x").steps(List.of(step, step)).build())
                .withMessage("Two steps have the id \"a\"");
    }

    @Test
    @DisplayName("what the factories make reads back as the same value")
    void factoriesRoundTrip() {
        final DocumentRef map = DocumentRef.of(ID);
        for (final Spot spot : List.of(Spot.cell(map, -3, 4), Spot.free(map, 48.5, 64),
                Spot.place(LocationRef.of(ID, ID)), Spot.near("tom"), Spot.near("tom").withLayer("roof"))) {
            assertThat(read(Spot.CODEC, write(Spot.CODEC, spot))).isEqualTo(spot);
            final CastStart start = CastStart.at(spot);
            assertThat(read(CastStart.CODEC, write(CastStart.CODEC, start))).isEqualTo(start);
        }
        for (final SceneTrigger trigger : List.of(SceneTrigger.named(), SceneTrigger.arrive(),
                SceneTrigger.talk("mira").once(true), SceneTrigger.after(map))) {
            assertThat(read(SceneTrigger.CODEC, write(SceneTrigger.CODEC, trigger))).isEqualTo(trigger);
        }
    }

    private static void kept(@NotNull final JsonNode before, @NotNull final JsonNode after,
                             @NotNull final String path) {
        if (before.isObject() && after.isObject()) {
            before.propertyNames().forEach(name -> {
                if (before.get(name).isObject() && before.get(name).isEmpty()) {
                    return; // it says nothing, so nothing is lost
                }
                assertThat(after.has(name)).as(path + "/" + name).isTrue();
                kept(before.get(name), after.get(name), path + "/" + name);
            });
        } else {
            assertThat(after.isArray()).as(path).isEqualTo(before.isArray());
            if (before.isArray()) {
                assertThat(after.size()).as(path).isEqualTo(before.size());
                for (int index = 0; index < before.size(); index++) {
                    kept(before.get(index), after.get(index), path + "/" + index);
                }
            } else {
                assertThat(after).as(path).isEqualTo(before);
            }
        }
    }

    private static <A> void survives(@NotNull final Codec<A> codec, @NotNull final JsonNode json) {
        final A value = read(codec, json);
        assertThat(write(codec, value)).isEqualTo(json);
        assertThat(read(codec, write(codec, value))).isEqualTo(value).hasSameHashCodeAs(value);
    }

    @NotNull
    private static <A> A read(@NotNull final Codec<A> codec, @NotNull final JsonNode json) {
        return codec.parse(JsonNodeOps.INSTANCE, json).getOrThrow(IllegalArgumentException::new);
    }

    @NotNull
    private static <A> JsonNode write(@NotNull final Codec<A> codec, @NotNull final A value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).getOrThrow(IllegalArgumentException::new);
    }

    @NotNull
    private static ObjectNode object(@NotNull final String json) {
        return (ObjectNode) JSON.readTree(json);
    }

    @NotNull
    private static ObjectNode scene(@NotNull final Random random) {
        final ObjectNode scene = later(object("{\"key\":\"meeting\"}"), random);
        if (random.nextBoolean()) {
            scene.set("map", document());
        }
        if (random.nextBoolean()) {
            scene.set("trigger", trigger(random));
        }
        if (random.nextBoolean()) {
            scene.putObject("world").put("minute", 1140);
        }
        if (random.nextBoolean()) {
            scene.put("skippable", false).put("depth", "bridge");
        }
        final int members = random.nextInt(4);
        for (int index = 0; index < members; index++) {
            scene.withArray("cast").add(member("m" + index, random));
        }
        final List<String> before = new ArrayList<>();
        final int steps = random.nextInt(6);
        for (int index = 0; index < steps; index++) {
            final String id = random.nextBoolean() ? "s" + index : StableIds.next();
            scene.withArray("steps").add(step(id, before, random));
            before.add(id);
        }
        return scene;
    }

    @NotNull
    private static ObjectNode member(@NotNull final String id, @NotNull final Random random) {
        final ObjectNode member = later(object("{\"who\":{\"player\":true}}").put("id", id), random);
        if (random.nextInt(4) == 0) {
            member.putObject("who").put("crowd", "villagers");
        }
        if (random.nextBoolean()) {
            member.set("from", castStart(random));
        }
        if (random.nextBoolean()) {
            member.put("look", "winter").put("after", "back");
        }
        return member;
    }

    @NotNull
    private static ObjectNode step(@NotNull final String id, @NotNull final List<String> before,
                                   @NotNull final Random random) {
        final ObjectNode step = later(object("{}").put("id", id), random);
        if (random.nextBoolean()) {
            step.put("length", random.nextInt(3000)).put("holds", false);
        }
        if (random.nextBoolean()) {
            step.put("note", "Slower?");
        }
        if (random.nextInt(3) == 0) {
            step.set("when", condition());
        }
        if (!before.isEmpty() && random.nextBoolean()) {
            step.set("start", stepStart(random, before));
        }
        if (!before.isEmpty() && random.nextInt(3) == 0) {
            step.putObject("in").put("step", before.getFirst()).put("outcome", "a1");
        }
        final ObjectNode payload = step.putObject("step");
        switch (random.nextInt(4)) {
            case 0 -> payload.put("$payload", "core.cutscene:walk").put("version", 1).set("data", walk(random));
            case 1 -> payload.put("$payload", "core.cutscene:change").put("version", 1).set("data", changes(random));
            case 2 -> payload.put("$payload", "core.cutscene:wait").put("version", 9).putObject("data")
                    .put("until", "noon");
            default -> payload.put("$payload", "other.module:dance").put("version", 3).set("data",
                    object("{\"turns\":[1,2,{\"fast\":null}]}"));
        }
        return step;
    }

    @NotNull
    private static ObjectNode walk(@NotNull final Random random) {
        final ObjectNode walk = later(object("{\"who\":\"mira\"}"), random);
        walk.set("to", spot(random));
        if (random.nextBoolean()) {
            walk.put("pace", 48);
        }
        if (random.nextBoolean()) {
            walk.put("blocked", random.nextBoolean() ? "stop" : "swim");
        }
        return walk;
    }

    @NotNull
    private static ObjectNode changes(@NotNull final Random random) {
        final ObjectNode changes = later(object("{}"), random);
        final ArrayNode effects = changes.putArray("effects");
        if (random.nextBoolean()) {
            effects.add(object("{\"set\":\"time\",\"minute\":60}"));
        }
        if (random.nextBoolean()) {
            effects.add(object("{\"set\":\"music\",\"track\":\"waltz\"}"));
        }
        if (random.nextBoolean()) {
            changes.put("lasts", true);
        }
        return changes;
    }

    @NotNull
    private static ObjectNode trigger(@NotNull final Random random) {
        final ObjectNode trigger = later(object("{}"), random);
        switch (random.nextInt(5)) {
            case 0 -> trigger.put("kind", "enter").set("place", spot(random));
            case 1 -> trigger.put("kind", "talk").put("who", "mira");
            case 2 -> trigger.put("kind", "after").set("scene", document());
            case 3 -> trigger.put("kind", "arrive");
            default -> trigger.put("kind", "full-moon").put("phase", 4);
        }
        if (random.nextBoolean()) {
            trigger.put("once", true).set("when", condition());
        }
        return trigger;
    }

    @NotNull
    private static ObjectNode castStart(@NotNull final Random random) {
        return switch (random.nextInt(3)) {
            case 0 -> later(object("{\"schedule\":true}"), random);
            case 1 -> later(object("{\"wherever\":true}"), random);
            default -> spot(random);
        };
    }

    @NotNull
    private static ObjectNode stepStart(@NotNull final Random random, @NotNull final List<String> before) {
        final ObjectNode start = later(object("{}"), random);
        final int kind = random.nextInt(3);
        if (kind < 2) {
            start.put(kind == 0 ? "with" : "after", before.get(random.nextInt(before.size())));
        }
        if (kind == 2 || random.nextBoolean()) {
            start.put("delay", 1 + random.nextInt(900));
        }
        return start;
    }

    @NotNull
    private static ObjectNode spot(@NotNull final Random random) {
        final ObjectNode spot = later(object("{}"), random);
        switch (random.nextInt(4)) {
            case 0 -> spot.put("at", "place").set("location", write(LocationRef.CODEC, LocationRef.of(ID, ID)));
            case 1 -> {
                spot.put("at", "cell").set("map", document());
                spot.put("x", random.nextInt(9) - 4).put("y", 2);
            }
            case 2 -> {
                spot.put("at", "free").set("map", document());
                spot.put("x", random.nextInt(9) + 0.5).put("y", 64);
            }
            default -> {
                spot.put("at", "near").put("who", "tom");
                if (random.nextBoolean()) {
                    spot.putArray("direction").add(1).add(-1);
                }
            }
        }
        if (random.nextBoolean()) {
            spot.put("layer", "bridge");
        }
        return spot;
    }

    @NotNull
    private static JsonNode document() {
        return write(DocumentRef.CODEC, DocumentRef.of(ID));
    }

    @NotNull
    private static ObjectNode condition() {
        return object("{\"term\":\"other.module/mood\",\"subject\":\"here\",\"params\":{\"is\":\"fine\"}}");
    }

    @NotNull
    private static ObjectNode later(@NotNull final ObjectNode node, @NotNull final Random random) {
        if (random.nextInt(3) == 0) {
            node.putObject("later").put("since", 9).putArray("list").add(1.5);
        }
        return node;
    }

    @NotNull
    private static ObjectNode damaged(@NotNull final ObjectNode node, @NotNull final Random random) {
        JsonNode target = node;
        while (true) {
            if (target instanceof final ArrayNode list && !list.isEmpty()) {
                target = list.get(random.nextInt(list.size()));
                continue;
            }
            if (!(target instanceof final ObjectNode object) || object.isEmpty()) {
                return node;
            }
            final List<String> names = new ArrayList<>(object.propertyNames());
            final String name = names.get(random.nextInt(names.size()));
            if (object.get(name).isContainer() && random.nextInt(4) != 0) {
                target = object.get(name);
                continue;
            }
            switch (random.nextInt(5)) {
                case 0 -> object.remove(name);
                case 1 -> object.putNull(name);
                case 2 -> object.put(name, random.nextInt(3));
                case 3 -> object.put(name, "Not an id");
                default -> object.putArray(name).add(true);
            }
            return node;
        }
    }
}
