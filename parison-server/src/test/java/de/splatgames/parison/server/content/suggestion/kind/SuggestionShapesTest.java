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

package de.splatgames.parison.server.content.suggestion.kind;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.server.common.actor.dto.AgentView;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.suggestion.dto.SuggestionViews;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the shapes of suggestions, how a new one meets an agent's open one, how a document fits them, and how the API
 * writes them, without a server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SuggestionShapesTest {

    /**
     * Reads JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Builds JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The project.
     */
    private static final UUID PROJECT = UUID.randomUUID();

    /**
     * The document.
     */
    private static final UUID DOCUMENT = UUID.randomUUID();

    /**
     * Returns the seeds: three in the gate, all in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(3, 41, 42, 43, 44, 45, 46, 47, 48, 49, 50);
    }

    @Test
    @DisplayName("value suggestions keep \"no value\" apart from null and need a path below the root")
    void paths() {
        final SuggestionDraft removal = SuggestionShapes.canonical(new SuggestionDraft(PROJECT, DOCUMENT,
                SuggestionKind.PATH, NODES.objectNode().put("path", "/title"), NODES.stringNode("Old"),
                MissingNode.getInstance(), "  two\n lines  "));
        assertThat(removal.proposed().isMissingNode()).isTrue();
        assertThat(removal.reason()).isEqualTo("two lines");
        final SuggestionDraft nulled = SuggestionShapes.canonical(new SuggestionDraft(PROJECT, DOCUMENT,
                SuggestionKind.PATH, NODES.objectNode().put("path", "/title"), null, NODES.nullNode(), null));
        assertThat(nulled.base()).isNull();
        assertThat(nulled.proposed().isNull()).isTrue();
        assertThatThrownBy(() -> SuggestionShapes.canonical(new SuggestionDraft(PROJECT, DOCUMENT,
                SuggestionKind.PATH, NODES.objectNode().put("path", ""), NODES.stringNode("a"), NODES.stringNode("b"),
                null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SuggestionShapes.canonical(new SuggestionDraft(PROJECT, DOCUMENT,
                SuggestionKind.PATH, NODES.objectNode().put("path", "/title"), null, MissingNode.getInstance(),
                null))).isInstanceOf(IllegalArgumentException.class);

        final ObjectNode removed = SuggestionViews.json(suggestion(removal), agent());
        assertThat(removed.has("proposed")).as("a removal proposes no value").isFalse();
        assertThat(removed.path("base").asString()).isEqualTo("Old");
        final ObjectNode nulls = SuggestionViews.json(suggestion(nulled), agent());
        assertThat(nulls.has("base")).as("a leaf that did not exist has no base").isFalse();
        assertThat(nulls.get("proposed").isNull()).as("null stays the value null").isTrue();
    }

    @Test
    @DisplayName("tile suggestions stay inside their chunk, name each cell once and keep base and proposal aligned")
    void cellShapes() {
        assertThatThrownBy(() -> cells(0, 0, "[32,0,1]", "[32,0,2]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cells(0, 0, "[1,0,1,1,0,1]", "[1,0,2,1,0,2]"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cells(0, 0, "[1,0,1]", "[2,0,2]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cells(0, 0, "[1,0,-1]", "[1,0,2]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cells(0, 0, "[1,0,4294967296]", "[1,0,2]"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(cells(-1, 2, "[31,31,4294967295]", "[31,31,0]").target().toString())
                .isEqualTo("{\"part\":\"tiles\",\"layer\":\"ground\",\"x\":-1,\"y\":2}");
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a chunk merged into the agent's open one has the cells of both, the newer value winning, in one fit")
    void chunksMerge(final long seed) {
        final ChaosRun run = new ChaosRun("chunk merge", seed);
        final Map<Integer, long[]> model = new HashMap<>();
        Suggestion open = null;
        for (int round = 0; round < 6; round++) {
            final Map<Integer, long[]> named = new HashMap<>();
            final StringBuilder base = new StringBuilder("[");
            final StringBuilder proposed = new StringBuilder("[");
            final int count = 1 + run.below(5);
            for (int index = 0; index < count; index++) {
                final int x = run.below(4);
                final int y = run.below(2);
                if (named.containsKey(y * GridChunk.SIZE + x)) {
                    continue;
                }
                final long[] values = {run.below(3), run.below(3)};
                named.put(y * GridChunk.SIZE + x, values);
                base.append(base.length() == 1 ? "" : ",").append(x).append(',').append(y).append(',')
                        .append(values[0]);
                proposed.append(proposed.length() == 1 ? "" : ",").append(x).append(',').append(y).append(',')
                        .append(values[1]);
            }
            final SuggestionDraft draft = cells(0, 0, base + "]", proposed + "]");
            run.step("suggest " + draft.proposed());
            final SuggestionDraft stored = open == null ? draft : SuggestionShapes.meet(open, draft).stored();
            model.putAll(named);
            open = suggestion(java.util.Objects.requireNonNull(stored));
            final long[][] before = SuggestionShapes.triples(java.util.Objects.requireNonNull(open.base()));
            final long[][] after = SuggestionShapes.triples(open.proposed());
            run.require(before.length == model.size(), () -> "the merged chunk has " + before.length + " cells, the "
                    + "model " + model.size());
            for (int index = 0; index < before.length; index++) {
                final long[] expected = model.get((int) (before[index][1] * GridChunk.SIZE + before[index][0]));
                final int cell = index;
                run.require(expected != null && expected[0] == before[cell][2] && expected[1] == after[cell][2],
                        () -> "cell " + before[cell][0] + "," + before[cell][1] + " merged wrongly");
            }
            final int[] values = new int[GridChunk.CELLS];
            for (final Map.Entry<Integer, long[]> cell : model.entrySet()) {
                values[cell.getKey()] = (int) (run.chance(0.5) ? cell.getValue()[0] : cell.getValue()[1]);
            }
            final Suggestion merged = open;
            run.require(!SuggestionFits.cellsFit(values, merged).stale(), () -> "cells holding base or proposal "
                    + "made the chunk stale");
            final int changed = run.pick(java.util.List.copyOf(model.keySet()));
            final long[] own = model.get(changed);
            final int other = (int) (Math.max(own[0], own[1]) + 1);
            values[changed] = other;
            run.require(SuggestionFits.cellsFit(values, merged).stale(), () -> "a cell holding neither base nor "
                    + "proposal left the chunk fitting");
        }
    }

    @Test
    @DisplayName("objects fit by the base check of the live operations: absent and null alike, numbers by value")
    void objectFits() {
        final Suggestion update = suggestion(SuggestionShapes.canonical(object("objects.update",
                "{\"name\":\"Well\",\"note\":null}", "\"changes\":{\"name\":\"Old well\",\"note\":\"deep\"}")));
        assertThat(SuggestionFits.objectFit(json("{\"name\":\"Well\",\"x\":1}"), update)).isEqualTo(Fit.BASE);
        assertThat(SuggestionFits.objectFit(json("{\"name\":\"Old well\",\"note\":\"deep\"}"), update))
                .isEqualTo(Fit.ALREADY);
        assertThat(SuggestionFits.objectFit(json("{\"name\":\"Mira's\"}"), update)).isEqualTo(Fit.CHANGED);
        assertThat(SuggestionFits.objectFit(null, update)).isEqualTo(Fit.CHANGED);

        final Suggestion move = suggestion(SuggestionShapes.canonical(object("objects.move", "{\"x\":1,\"y\":2}",
                "\"x\":5,\"y\":6")));
        assertThat(SuggestionFits.objectFit(json("{\"x\":1.0,\"y\":2}"), move)).isEqualTo(Fit.BASE);
        assertThat(SuggestionFits.objectFit(json("{\"x\":3,\"y\":2}"), move)).isEqualTo(Fit.CHANGED);

        final Suggestion create = suggestion(SuggestionShapes.canonical(object("objects.create", null,
                "\"object\":{\"name\":\"Gate\",\"x\":1,\"y\":1}")));
        assertThat(SuggestionFits.objectFit(null, create)).isEqualTo(Fit.BASE);
        assertThat(SuggestionFits.objectFit(json("{\"name\":\"Other\"}"), create)).isEqualTo(Fit.CHANGED);
        assertThat(create.proposed().path("data").has("base")).isFalse();
        assertThatThrownBy(() -> SuggestionShapes.canonical(object("objects.update", null,
                "\"changes\":{\"name\":\"x\"}"))).as("a change names what it read").isInstanceOf(
                IllegalArgumentException.class);
        assertThatThrownBy(() -> SuggestionShapes.canonical(new SuggestionDraft(PROJECT, DOCUMENT,
                SuggestionKind.OBJECT, json("{\"part\":\"pins\",\"layer\":\"m\",\"id\":\"a\"}"), null,
                json("{\"kind\":\"objects.create\",\"data\":{\"id\":\"b\",\"object\":{}}}"), null)))
                .as("the payload names the target's object").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("document suggestions name the type of a creation as module:type and a version for the rest")
    void documents() {
        assertThatThrownBy(() -> SuggestionShapes.canonical(new SuggestionDraft(PROJECT, null,
                SuggestionKind.DOCUMENT, json("{\"action\":\"create\"}"), null, json("{\"type\":\"sheet\","
                + "\"name\":\"A\",\"content\":{}}"), null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SuggestionShapes.canonical(new SuggestionDraft(PROJECT, DOCUMENT,
                SuggestionKind.DOCUMENT, json("{\"action\":\"delete\"}"), null, json("{}"), null)))
                .isInstanceOf(IllegalArgumentException.class);
        final SuggestionDraft move = SuggestionShapes.canonical(new SuggestionDraft(PROJECT, DOCUMENT,
                SuggestionKind.DOCUMENT, json("{\"action\":\"move\"}"), json("{\"version\":3}"),
                json("{\"folder\":null}"), null));
        assertThat(move.proposed().get("folder").isNull()).isTrue();
    }

    /**
     * Builds a tile suggestion of the ground layer, canonical.
     *
     * @param x        the chunk's column
     * @param y        the chunk's row
     * @param base     the base as JSON text
     * @param proposed the proposal as JSON text
     * @return the canonical draft
     */
    @NotNull
    private static SuggestionDraft cells(final int x, final int y, @NotNull final String base,
                                         @NotNull final String proposed) {
        return SuggestionShapes.canonical(new SuggestionDraft(PROJECT, DOCUMENT, SuggestionKind.CELLS,
                NODES.objectNode().put("layer", "ground").put("y", y).put("part", "tiles").put("x", x),
                json(base), (ArrayNode) json(proposed), null));
    }

    /**
     * Builds an object suggestion on a pin.
     *
     * @param kind the operation's kind
     * @param base the base as JSON text, or {@code null}
     * @param rest the rest of the payload
     * @return the draft
     */
    @NotNull
    private static SuggestionDraft object(@NotNull final String kind, @Nullable final String base,
                                          @NotNull final String rest) {
        return new SuggestionDraft(PROJECT, DOCUMENT, SuggestionKind.OBJECT,
                json("{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"w\"}"), base == null ? null : json(base),
                json("{\"kind\":\"" + kind + "\",\"data\":{" + rest + "}}"), null);
    }

    /**
     * Stores a draft as an open suggestion, in memory.
     *
     * @param draft the draft
     * @return the suggestion
     */
    @NotNull
    private static Suggestion suggestion(@NotNull final SuggestionDraft draft) {
        return new Suggestion(UUID.randomUUID(), draft.projectId(), draft.documentId(), UUID.randomUUID(),
                UUID.randomUUID(), "Claude", UUID.randomUUID(), draft.kind(), draft.target(), draft.base(),
                draft.proposed(), draft.reason(), SuggestionStatus.OPEN, Instant.now(), null, null, null);
    }

    /**
     * Returns an agent for the API's answers.
     *
     * @return the agent
     */
    @NotNull
    private static AgentView agent() {
        return new AgentView(UUID.randomUUID(), "Claude", false, UUID.randomUUID(), "Aiko");
    }

    /**
     * Parses JSON.
     *
     * @param text the text
     * @return the value
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return MAPPER.readTree(text);
    }
}
