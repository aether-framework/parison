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


package de.splatgames.parison.npc.appearance;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.appearance.Composition;
import de.splatgames.parison.npc.api.appearance.Layer;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.Pixels;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.appearance.VariantChoice;
import de.splatgames.parison.npc.api.rig.Color;
import de.splatgames.parison.npc.api.rig.FrameRect;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.world.api.condition.Condition;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs the shared appearance cases - draw lists, variant merges, frames, variant picks and pixel composition - which
 * the browser's preview runs as well, so the preview and the baked export agree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DrawListCasesTest {

    /**
     * Reads and writes JSON text.
     */
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /**
     * The shared cases.
     */
    private static final JsonNode CASES = read();

    /**
     * The rig every case draws with.
     */
    private static final RigContent RIG = RigContent.CODEC.parse(JsonNodeOps.INSTANCE,
            CASES.get("rig").get("content")).result().orElseThrow();

    @Test
    @DisplayName("the shared file has cases of every kind")
    void casesThere() {
        for (final String kind : List.of("drawList", "effective", "frames", "variants", "rolls", "pixels")) {
            assertThat(CASES.get(kind).size()).as(kind).isGreaterThanOrEqualTo(5);
        }
    }

    @Test
    @DisplayName("the rig's stored form reads and writes back unchanged")
    void rigRoundTrip() {
        assertThat(RigContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, RIG).result().orElseThrow())
                .isEqualTo(CASES.get("rig").get("content"));
        assertThat(RIG.sheetWidth()).isEqualTo(CASES.get("sheetSize").get("width").asLong());
        assertThat(RIG.sheetHeight()).isEqualTo(CASES.get("sheetSize").get("height").asLong());
    }

    /**
     * Lists the cases of one kind.
     *
     * @param kind the kind
     * @return its cases
     */
    @NotNull
    private static Stream<JsonNode> of(@NotNull final String kind) {
        final List<JsonNode> cases = new ArrayList<>();
        CASES.get(kind).forEach(cases::add);
        return cases.stream();
    }

    /**
     * Lists the draw list cases.
     *
     * @return the cases
     */
    @NotNull
    static Stream<JsonNode> drawList() {
        return of("drawList");
    }

    /**
     * Lists the variant merge cases.
     *
     * @return the cases
     */
    @NotNull
    static Stream<JsonNode> effective() {
        return of("effective");
    }

    /**
     * Lists the frame cases.
     *
     * @return the cases
     */
    @NotNull
    static Stream<JsonNode> frames() {
        return of("frames");
    }

    /**
     * Lists the variant pick cases.
     *
     * @return the cases
     */
    @NotNull
    static Stream<JsonNode> variants() {
        return of("variants");
    }

    /**
     * Lists the roll cases.
     *
     * @return the cases
     */
    @NotNull
    static Stream<JsonNode> rolls() {
        return of("rolls");
    }

    /**
     * Lists the pixel cases.
     *
     * @return the cases
     */
    @NotNull
    static Stream<JsonNode> pixels() {
        return of("pixels");
    }

    /**
     * Draws a look and compares the layers.
     *
     * @param testCase the case
     */
    @ParameterizedTest(name = "{index}")
    @MethodSource("drawList")
    void drawsTheSameLayers(@NotNull final JsonNode testCase) {
        final Look look = look(testCase.get("look"));
        final ArrayNode drawn = JsonNodeFactory.instance.arrayNode();
        for (final Layer layer : Composition.layers(RIG, look)) {
            drawn.add(json(layer));
        }
        assertThat(drawn).as(testCase.get("name").asString()).isEqualTo(testCase.get("expect"));
    }

    /**
     * Merges a variant into a look and compares the result.
     *
     * @param testCase the case
     */
    @ParameterizedTest(name = "{index}")
    @MethodSource("effective")
    void mergesTheSameLook(@NotNull final JsonNode testCase) {
        final Look merged = Composition.effective(look(testCase.get("base")), look(testCase.get("variant")));
        assertThat(Look.CODEC.encodeStart(JsonNodeOps.INSTANCE, merged).result().orElseThrow())
                .as(testCase.get("name").asString()).isEqualTo(testCase.get("expect"));
    }

    /**
     * Finds a frame and compares it.
     *
     * @param testCase the case
     */
    @ParameterizedTest(name = "{index}")
    @MethodSource("frames")
    void findsTheSameFrame(@NotNull final JsonNode testCase) {
        final Optional<FrameRect> frame = RIG.frame(testCase.get("animation").asString(),
                testCase.get("direction").asString(), testCase.get("index").asInt());
        final JsonNode expect = testCase.get("expect");
        if (expect.isNull()) {
            assertThat(frame).isEmpty();
        } else {
            assertThat(frame).contains(new FrameRect(expect.get("x").asInt(), expect.get("y").asInt(),
                    expect.get("width").asInt(), expect.get("height").asInt()));
        }
    }

    /**
     * Picks a variant, in the stored order and shuffled, and compares the pick.
     *
     * @param testCase the case
     */
    @ParameterizedTest(name = "{index}")
    @MethodSource("variants")
    void picksTheSameVariant(@NotNull final JsonNode testCase) {
        final Map<String, Boolean> holds = new HashMap<>();
        final List<Variant> variants = new ArrayList<>();
        for (final JsonNode variant : testCase.get("variants")) {
            final String id = variant.get("id").asString();
            holds.put(id, variant.get("holds").asBoolean());
            variants.add(new Variant(id, "Variant", Condition.ALWAYS, variant.get("precedence").asInt(),
                    variant.get("weight").asInt(), look(CASES.get("drawList").get(0).get("look"))));
        }
        final String character = testCase.get("characterId").asString();
        final long day = testCase.get("day").asLong();
        final JsonNode expect = testCase.get("expect");
        final Optional<String> picked = VariantChoice.pick(variants, variant -> holds.get(variant.id()), character,
                day).map(Variant::id);
        assertThat(picked).as(testCase.get("name").asString())
                .isEqualTo(expect.isNull() ? Optional.empty() : Optional.of(expect.asString()));
        Collections.shuffle(variants, new Random(day));
        assertThat(VariantChoice.pick(variants, variant -> holds.get(variant.id()), character, day)
                .map(Variant::id)).isEqualTo(picked);
    }

    /**
     * Rolls the number of a character's day and compares it.
     *
     * @param testCase the case
     */
    @ParameterizedTest(name = "{index}")
    @MethodSource("rolls")
    void rollsTheSameNumber(@NotNull final JsonNode testCase) {
        assertThat(VariantChoice.roll(testCase.get("characterId").asString(), testCase.get("day").asLong()))
                .isEqualTo(testCase.get("expect").asLong());
    }

    /**
     * Composes pixels and compares them.
     *
     * @param testCase the case
     */
    @ParameterizedTest(name = "{index}")
    @MethodSource("pixels")
    void composesTheSamePixels(@NotNull final JsonNode testCase) {
        final int[] canvas = argb(testCase.get("below"));
        for (final JsonNode layer : testCase.get("layers")) {
            final int[] pixels = argb(layer.get("pixels"));
            final Map<Color, Color> recolor = new LinkedHashMap<>();
            layer.get("recolor").properties().forEach(entry -> recolor.put(color(entry.getKey()),
                    color(entry.getValue().asString())));
            Pixels.recolor(pixels, recolor);
            Pixels.over(canvas, pixels);
        }
        assertThat(canvas).as(testCase.get("name").asString()).isEqualTo(argb(testCase.get("expect")));
    }

    /**
     * Reads a look of a case.
     *
     * @param node the stored look
     * @return the look
     */
    @NotNull
    static Look look(@NotNull final JsonNode node) {
        return Look.CODEC.parse(JsonNodeOps.INSTANCE, node).result().orElseThrow();
    }

    /**
     * Writes a layer in the form of the cases.
     *
     * @param layer the layer
     * @return its JSON
     */
    @NotNull
    private static ObjectNode json(@NotNull final Layer layer) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        layer.slot().ifPresent(slot -> node.put("slot", slot));
        layer.part().ifPresent(part -> node.put("part", part));
        node.set("sheet", AssetRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, layer.sheet()).result().orElseThrow());
        final ObjectNode recolor = node.putObject("recolor");
        layer.recolor().forEach((from, to) -> recolor.put(from.hex(), to.hex()));
        return node;
    }

    /**
     * Reads a color.
     *
     * @param text {@code "#rrggbb"}
     * @return the color
     */
    @NotNull
    private static Color color(@NotNull final String text) {
        return Objects.requireNonNull(Color.parse(text), text);
    }

    /**
     * Reads pixels written {@code "#aarrggbb"}.
     *
     * @param node the array
     * @return the pixels, alpha highest
     */
    @NotNull
    private static int[] argb(@NotNull final JsonNode node) {
        final int[] pixels = new int[node.size()];
        for (int index = 0; index < pixels.length; index++) {
            pixels[index] = Integer.parseUnsignedInt(node.get(index).asString().substring(1), 16);
        }
        return pixels;
    }

    /**
     * Reads the shared file.
     *
     * @return its content
     */
    @NotNull
    private static JsonNode read() {
        try (InputStream input = Objects.requireNonNull(
                DrawListCasesTest.class.getResourceAsStream("/appearance/drawlist-cases.json"), "cases")) {
            return JSON.readTree(input);
        } catch (final IOException failure) {
            throw new IllegalStateException("The shared appearance cases cannot be read", failure);
        }
    }
}
