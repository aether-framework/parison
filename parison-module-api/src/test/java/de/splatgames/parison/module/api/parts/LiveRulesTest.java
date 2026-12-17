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

package de.splatgames.parison.module.api.parts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.fixture.Plot;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridEdit;
import de.splatgames.parison.module.api.parts.grid.GridRule;
import de.splatgames.parison.module.api.parts.object.ObjectEdit;
import de.splatgames.parison.module.api.parts.object.ObjectRule;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the rules of live edits a {@link DocumentParts} declaration carries: {@link GridRule}, {@link ObjectRule},
 * {@link GridEdit} and {@link ObjectEdit}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class LiveRulesTest {

    /**
     * Reads JSON for the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The head of an eight by four plot.
     */
    private static final JsonNode HEAD = MAPPER.readTree("{\"width\":8,\"height\":4}");

    /**
     * The id of a spot.
     */
    private static final String SPOT = "019a0000-0000-7000-8000-000000000001";

    @Test
    @DisplayName("a grid rule sees the decoded head and the edit, and its reason reaches the caller")
    void gridRule() {
        assertThat(Plot.PARTS.checkGrid(HEAD, "tiles", edit("ground", 0, 0, 7, 3))).isEmpty();
        assertThat(Plot.PARTS.checkGrid(HEAD, "tiles", edit("ground", 0, 0, 8, 3))).contains("out-of-bounds");
        assertThat(Plot.PARTS.checkGrid(HEAD, "tiles", edit("roof", 0, 0, 1, 1))).contains("unknown-layer");
        assertThat(Plot.PARTS.checkGrid(MAPPER.readTree("{\"width\":\"wide\"}"), "tiles", edit("ground", 0, 0, 1,
                1))).contains("invalid-head");
        assertThat(Plot.PARTS.checkGrid(HEAD, "spots", edit("ground", 0, 0, 99, 99))).isEmpty();
    }

    @Test
    @DisplayName("an object rule sees the objects decoded with the kind's codec")
    void objectRule() {
        final JsonNode short1 = MAPPER.readTree("{\"name\":\"well\",\"x\":1.0,\"y\":2.0}");
        final JsonNode long1 = MAPPER.readTree("{\"name\":\"a long name\",\"x\":1.0,\"y\":2.0}");

        assertThat(Plot.PARTS.checkObject(HEAD, "spots", "spots", SPOT, null, short1)).isEmpty();
        assertThat(Plot.PARTS.checkObject(HEAD, "spots", "spots", SPOT, short1, long1)).contains("name-too-long");
        assertThat(Plot.PARTS.checkObject(HEAD, "spots", "spots", SPOT, long1, null)).isEmpty();
        assertThat(Plot.PARTS.checkObject(HEAD, "spots", "spots", SPOT, null, MAPPER.readTree("{\"x\":\"no\"}")))
                .contains("invalid");
        assertThatThrownBy(() -> Plot.PARTS.checkObject(HEAD, "spots", "spots", SPOT, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a rule that throws, returns null or a reason of another form refuses the edit")
    void misbehavingRules() {
        final DocumentParts<Plot, Plot.Head> throwing = DocumentParts.of(Plot.Head.class, Plot::split, Plot::assemble)
                .withGrid(Grid.kind("tiles"), (head, edit) -> {
                    throw new IllegalStateException("boom");
                });
        final DocumentParts<Plot, Plot.Head> nulls = DocumentParts.of(Plot.Head.class, Plot::split, Plot::assemble)
                .withGrid(Grid.kind("tiles"), (head, edit) -> null);
        final DocumentParts<Plot, Plot.Head> shouting = DocumentParts.of(Plot.Head.class, Plot::split,
                Plot::assemble).withGrid(Grid.kind("tiles"), (head, edit) -> Optional.of("NOT OK"));

        assertThat(throwing.checkGrid(HEAD, "tiles", edit("ground", 0, 0, 0, 0))).contains("refused");
        assertThat(nulls.checkGrid(HEAD, "tiles", edit("ground", 0, 0, 0, 0))).contains("refused");
        assertThat(shouting.checkGrid(HEAD, "tiles", edit("ground", 0, 0, 0, 0))).contains("refused");
    }

    @Test
    @DisplayName("a grid kind added without a rule accepts every edit, and a kind of the wrong value type is refused")
    void declarations() {
        final DocumentParts<Plot, Plot.Head> plain = DocumentParts.of(Plot.Head.class, Plot::split, Plot::assemble)
                .withKind(Grid.kind("tiles"));

        assertThat(plain.checkGrid(HEAD, "tiles", edit("anything", -9, -9, 99, 99))).isEmpty();
        assertThatThrownBy(() -> plain.withGrid(Grid.kind("tiles"), (head, edit) -> Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("added already");
        assertThat(Plot.PARTS.kinds()).extracting(PartKind::name).containsExactly("tiles", "spots");
    }

    @Test
    @DisplayName("an edit's box tells whether it lies inside a rectangle; an edit has a cell and keeps its values")
    void edits() {
        final GridEdit edit = new GridEdit("ground", 2, 3, 5, 6, 4, List.of(1L, 4_294_967_295L));

        assertThat(edit.within(2, 3, 4, 4)).isTrue();
        assertThat(edit.within(2, 3, 3, 4)).isFalse();
        assertThat(edit.within(3, 3, 4, 4)).isFalse();
        assertThat(edit.values()).containsExactly(1L, 4_294_967_295L);
        assertThatThrownBy(() -> new GridEdit("ground", 1, 0, 0, 0, 1, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GridEdit("ground", 0, 0, 0, 0, 0, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        final ObjectEdit<Plot.Spot> creation = new ObjectEdit<>("spots", SPOT, null, new Plot.Spot("a", 0, 0));
        assertThat(creation.creates()).isTrue();
        assertThat(creation.deletes()).isFalse();
        assertThatThrownBy(() -> new ObjectEdit<Plot.Spot>("spots", SPOT, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a stamp gives a created object a number counted in the head and returns both encoded")
    void stamps() {
        final DocumentParts<Plot, Plot.Head> numbered = DocumentParts.of(Plot.Head.class, Plot::split, Plot::assemble)
                .withObjects(Plot.SPOTS, (head, edit) -> Optional.empty(), (head, layer, spot) -> new Stamped<>(
                        new Plot.Head(head.width() + 1, head.height()),
                        new Plot.Spot(layer + "-" + head.width(), spot.x(), spot.y())));
        final JsonNode spot = MAPPER.readTree("{\"name\":\"\",\"x\":1.5,\"y\":2.0}");

        final Stamped<JsonNode, JsonNode> stamped = numbered.stampObject(HEAD, "spots", "east", SPOT, spot)
                .result().orElseThrow();

        assertThat(stamped.head().toString()).isEqualTo("{\"width\":9,\"height\":4}");
        assertThat(stamped.object().toString()).isEqualTo("{\"name\":\"east-8\",\"x\":1.5,\"y\":2.0}");
        final Stamped<JsonNode, JsonNode> plain = Plot.PARTS.stampObject(HEAD, "spots", "east", SPOT, spot)
                .result().orElseThrow();
        assertThat(plain.head()).as("a kind without a stamp keeps its inputs").isSameAs(HEAD);
        assertThat(plain.object()).isSameAs(spot);
        assertThat(numbered.stampObject(HEAD, "tiles", "east", SPOT, spot).result().orElseThrow().object())
                .as("a kind of another name is not stamped").isSameAs(spot);
    }

    @Test
    @DisplayName("a stamp that fails, or what it cannot decode or encode, refuses the creation with a reason")
    void stampRefusals() {
        final JsonNode spot = MAPPER.readTree("{\"name\":\"\",\"x\":1.5,\"y\":2.0}");
        final DocumentParts<Plot, Plot.Head> throwing = DocumentParts.of(Plot.Head.class, Plot::split,
                Plot::assemble).withObjects(Plot.SPOTS, (head, edit) -> Optional.empty(), (head, layer, created) -> {
                    throw new IllegalStateException("boom");
                });
        final DocumentParts<Plot, Plot.Head> nulls = DocumentParts.of(Plot.Head.class, Plot::split,
                Plot::assemble).withObjects(Plot.SPOTS, (head, edit) -> Optional.empty(), (head, layer, created) ->
                null);
        final DocumentParts<Plot, Plot.Head> fine = DocumentParts.of(Plot.Head.class, Plot::split,
                Plot::assemble).withObjects(Plot.SPOTS, (head, edit) -> Optional.empty(), (head, layer, created) ->
                new Stamped<>(head, created));

        assertThat(throwing.stampObject(HEAD, "spots", "east", SPOT, spot).error()).contains("refused");
        assertThat(nulls.stampObject(HEAD, "spots", "east", SPOT, spot).error()).contains("refused");
        assertThat(fine.stampObject(MAPPER.readTree("{\"width\":\"wide\"}"), "spots", "east", SPOT, spot).error())
                .contains("invalid-head");
        assertThat(fine.stampObject(HEAD, "spots", "east", SPOT, MAPPER.readTree("{\"x\":\"no\"}")).error())
                .contains("invalid");
        assertThat(fine.stampObject(HEAD, "spots", "east", SPOT, spot).result().orElseThrow().object().toString())
                .isEqualTo("{\"name\":\"\",\"x\":1.5,\"y\":2.0}");
        assertThatThrownBy(() -> fine.withObjects(ObjectSet.kind("more", Plot.Spot.class),
                (head, edit) -> Optional.empty(), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Stamped<>(null, spot)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Returns an edit of one value over a box.
     *
     * @param layer the layer
     * @param minX  the leftmost column
     * @param minY  the top row
     * @param maxX  the rightmost column
     * @param maxY  the bottom row
     * @return the edit
     */
    @NotNull
    private static GridEdit edit(@NotNull final String layer,
                                 final int minX,
                                 final int minY,
                                 final int maxX,
                                 final int maxY) {
        return new GridEdit(layer, minX, minY, maxX, maxY, 1, List.of(1L));
    }

    @Test
    @DisplayName("a guard needs an object kind the type stores, and a later guard of the kind replaces the first")
    void guardsObjectKinds() {
        final ReferenceKind first = ReferenceKind.of(ModuleId.of("acme.plots"), "spot", LocalizedText.of("Spot"));
        final ReferenceKind second = ReferenceKind.of(ModuleId.of("acme.plots"), "place", LocalizedText.of("Place"));

        final DocumentParts<?, ?> guarded = Plot.PARTS.withGuard(Plot.SPOTS, first).withGuard(Plot.SPOTS, second);
        assertThat(guarded.guardOf(Plot.SPOTS.name())).contains(second);
        assertThat(Plot.PARTS.guardOf(Plot.SPOTS.name())).isEmpty();
        assertThat(guarded.guardOf("nothing")).isEmpty();
        assertThatThrownBy(() -> Plot.PARTS.withGuard(ObjectSet.kind("other", Plot.Spot.class), first))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("withObjects");
        assertThatThrownBy(() -> Plot.PARTS.withGuard(Plot.SPOTS, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Plot.PARTS.withGuard(null, first)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> guarded.guardOf(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("layers and their kinds are read from a head; no declaration, a broken head or module name none")
    void namesLayers() {
        final JsonMapper mapper = JsonMapper.builder().build();
        final JsonNode head = mapper.readTree("{\"width\":2,\"height\":1}");

        final DocumentParts<Plot, Plot.Head> named = Plot.PARTS.withLayers(read -> Map.of("layer" + read.width(),
                "tiles" + read.height()));
        assertThat(named.namesLayers()).isTrue();
        assertThat(Plot.PARTS.namesLayers()).isFalse();
        assertThat(named.layersOf(head)).contains(Map.of("layer2", "tiles1"));
        assertThat(named.withLayers(read -> Map.of("later", "tiles")).layersOf(head))
                .as("a later call replaces an earlier one").contains(Map.of("later", "tiles"));
        assertThat(Plot.PARTS.layersOf(head)).isEmpty();
        assertThat(named.layersOf(mapper.readTree("[]"))).isEmpty();
        assertThat(Plot.PARTS.withLayers(read -> {
            throw new IllegalStateException("broken module");
        }).layersOf(head)).isEmpty();
        assertThat(named.layersOf(Plot.SPOTS.name(), head)).as("the layers are no guard").isEmpty();
        assertThatThrownBy(() -> Plot.PARTS.withLayers(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> named.layersOf(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("an agent head rule sees both heads decoded; no rule accepts, a broken head or module refuses")
    void agentHeadRule() {
        final JsonMapper mapper = JsonMapper.builder().build();
        final JsonNode narrow = mapper.readTree("{\"width\":2,\"height\":1}");
        final JsonNode wide = mapper.readTree("{\"width\":4,\"height\":1}");
        final DocumentParts<Plot, Plot.Head> ruled = Plot.PARTS.withAgentHeadRule((before, after) ->
                after.width() < before.width() ? Optional.of("The plot only grows.") : Optional.empty());

        assertThat(ruled.checkAgentHead(narrow, wide)).isEmpty();
        assertThat(ruled.checkAgentHead(wide, narrow)).contains("The plot only grows.");
        assertThat(Plot.PARTS.checkAgentHead(wide, narrow)).as("no rule, nothing to refuse").isEmpty();
        assertThat(ruled.checkAgentHead(mapper.readTree("[]"), wide)).as("a head that is not read is refused")
                .hasValueSatisfying(reason -> assertThat(reason).contains("cannot be read"));
        assertThat(ruled.checkAgentHead(narrow, mapper.readTree("[]"))).isPresent();
        assertThat(Plot.PARTS.withAgentHeadRule((before, after) -> {
            throw new IllegalStateException("broken module");
        }).checkAgentHead(narrow, wide)).as("a failing module refuses rather than lets the change through")
                .isPresent();
        assertThat(Plot.PARTS.withAgentHeadRule((before, after) -> Optional.of(" ")).checkAgentHead(narrow, wide))
                .as("a blank reason still refuses").hasValueSatisfying(reason -> assertThat(reason).isNotBlank());
        assertThat(ruled.withAgentHeadRule((before, after) -> Optional.empty()).checkAgentHead(wide, narrow))
                .as("a later call replaces an earlier one").isEmpty();
        assertThatThrownBy(() -> Plot.PARTS.withAgentHeadRule(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ruled.checkAgentHead(null, wide)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ruled.checkAgentHead(wide, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a guard that names the layers reads them from a stored head, and never fails on one it cannot read")
    void namesGuardedLayers() {
        final ReferenceKind spot = ReferenceKind.of(ModuleId.of("acme.plots"), "spot", LocalizedText.of("Spot"));
        final JsonMapper mapper = JsonMapper.builder().build();
        final JsonNode head = mapper.readTree("{\"width\":2,\"height\":1}");

        final DocumentParts<Plot, Plot.Head> guarded = Plot.PARTS.withGuard(Plot.SPOTS, spot,
                read -> Set.of("layer" + read.width(), "spots"));
        assertThat(guarded.guardOf(Plot.SPOTS.name())).contains(spot);
        assertThat(guarded.layersOf(Plot.SPOTS.name(), head)).contains(Set.of("layer2", "spots"));
        assertThat(guarded.layersOf(Plot.SPOTS.name(), mapper.readTree("[]"))).isEmpty();
        assertThat(guarded.layersOf(Plot.TILES.name(), head)).isEmpty();
        assertThat(Plot.PARTS.withGuard(Plot.SPOTS, spot).layersOf(Plot.SPOTS.name(), head)).isEmpty();
        assertThat(Plot.PARTS.withGuard(Plot.SPOTS, spot, read -> {
            throw new IllegalStateException("broken module");
        }).layersOf(Plot.SPOTS.name(), head)).isEmpty();
        assertThatThrownBy(() -> Plot.PARTS.withGuard(Plot.SPOTS, spot, null))
                .isInstanceOf(NullPointerException.class);
    }
}
