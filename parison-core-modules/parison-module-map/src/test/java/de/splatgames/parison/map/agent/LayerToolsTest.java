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

package de.splatgames.parison.map.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.agent.LayerWriting.AddLayer;
import de.splatgames.parison.map.api.agent.LayerWriting.ChangeLayers;
import de.splatgames.parison.map.api.agent.LayerWriting.LayerAdded;
import de.splatgames.parison.map.api.agent.LayerWriting.LayerChange;
import de.splatgames.parison.map.api.agent.LayerWriting.LayerRemoved;
import de.splatgames.parison.map.api.agent.LayerWriting.LayersChanged;
import de.splatgames.parison.map.api.agent.LayerWriting.NewLayerKind;
import de.splatgames.parison.map.api.agent.LayerWriting.RemoveLayer;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the layer tools: where a layer is added, what a change and a move do, what a removal takes along and that
 * undoing it brings back, and every refusal, including those of locked layers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LayerToolsTest {

    /**
     * The module under test.
     */
    private static final ModuleTester MAPS = ModuleTester.of(MapModule.class);

    /**
     * Every kind of layer an agent can add, for the seeded runs to pick from.
     */
    private static final List<NewLayerKind> LAYER_KINDS = List.of(NewLayerKind.values());

    /**
     * The village's reference.
     */
    private static final DocumentRef VILLAGE = DocumentRef.of(MapFixtures.VILLAGE);

    @Test
    @DisplayName("adds a layer at the top of the map, sized and named as the editor does, with the next Tiled id")
    void addsOnTop() {
        final ToolRunResult<LayerAdded> result = add(new AddLayer(MapFixtures.VILLAGE, NewLayerKind.TILES,
                Optional.empty(), Optional.empty(), Optional.empty()));

        final LayerAdded added = result.requireOutput();
        assertThat(StableIds.isValid(added.id())).isTrue();
        assertThat(added.tmxId()).isEqualTo(7);
        assertThat(added.name()).isEqualTo("Tile Layer 4");
        final TileMap after = stored(result);
        assertThat(after.head().layers()).extracting(Layer::id)
                .containsExactly("terrain", "objects", "locked", "walk", added.id());
        final Layer layer = after.head().layer(added.id()).orElseThrow();
        assertThat(layer.kind()).isEqualTo(LayerKind.TILES);
        assertThat(layer.width()).isEqualTo(after.head().width());
        assertThat(layer.height()).isEqualTo(after.head().height());
        assertThat(layer.visible()).isTrue();
        assertThat(layer.locked()).isFalse();
        assertThat(after.tilesOf(added.id())).isPresent();
        assertThat(after.head().nextLayerId()).isEqualTo(8);
    }

    @Test
    @DisplayName("adds right above a named layer in its group, and at the top of a named group")
    void addsAboveAndInto() {
        final ToolRunResult<LayerAdded> above = add(new AddLayer(MapFixtures.VILLAGE, NewLayerKind.OBJECTS,
                Optional.of("Markers"), Optional.of("ground"), Optional.empty()));
        final Layer terrain = stored(above).head().layer("terrain").orElseThrow();
        assertThat(terrain.layers()).extracting(Layer::id)
                .containsExactly("ground", above.requireOutput().id(), "decoration");
        assertThat(above.requireOutput().name()).isEqualTo("Markers");

        final ToolRunResult<LayerAdded> into = add(new AddLayer(MapFixtures.VILLAGE, NewLayerKind.GROUP,
                Optional.empty(), Optional.empty(), Optional.of("terrain")));
        assertThat(stored(into).head().layer("terrain").orElseThrow().layers()).extracting(Layer::id)
                .containsExactly("ground", "decoration", into.requireOutput().id());
        assertThat(into.requireOutput().name()).isEqualTo("Group 2");

        final ToolRunResult<LayerAdded> image = add(new AddLayer(MapFixtures.VILLAGE, NewLayerKind.IMAGE,
                Optional.empty(), Optional.of("walk"), Optional.empty()));
        assertThat(image.requireOutput().name()).isEqualTo("Image Layer 1");
        assertThat(stored(image).head().layers()).extracting(Layer::id).last().isEqualTo(
                image.requireOutput().id());
    }

    @Test
    @DisplayName("refuses to add with two places, at an unknown layer, into a non-group or into a locked group")
    void refusesBadAdds() {
        assertThat(add(new AddLayer(MapFixtures.VILLAGE, NewLayerKind.TILES, Optional.empty(), Optional.of("ground"),
                Optional.of("terrain"))).failure()).contains("not both");
        assertThat(add(new AddLayer(MapFixtures.VILLAGE, NewLayerKind.TILES, Optional.empty(), Optional.of("gone"),
                Optional.empty())).failure()).contains("no layer gone");
        assertThat(add(new AddLayer(MapFixtures.VILLAGE, NewLayerKind.TILES, Optional.empty(), Optional.empty(),
                Optional.of("objects"))).failure()).contains("group");
        final ProjectDocument<TileMap> lockedGroup = lockedTerrain();
        assertThat(MAPS.tool(MapAgent.LAYER_ADD).documents(lockedGroup).call(new AddLayer(MapFixtures.VILLAGE,
                NewLayerKind.TILES, Optional.empty(), Optional.empty(), Optional.of("terrain"))).failure())
                .contains("locked");
        assertThat(MAPS.tool(MapAgent.LAYER_ADD).documents(lockedGroup).call(new AddLayer(MapFixtures.VILLAGE,
                NewLayerKind.TILES, Optional.empty(), Optional.of("ground"), Optional.empty())).failure())
                .contains("locked");
    }

    @Test
    @DisplayName("changes only the values given, counts changes that change nothing as unchanged")
    void changesSettings() {
        final ToolRunResult<LayersChanged> result = change(
                LayerChangeBuilder.of("ground").name("Earth").visible(false).opacity(0.5).tint("#80ff0000")
                        .build(),
                LayerChangeBuilder.of("objects").visible(true).build(),
                LayerChangeBuilder.of("decoration").locked(true).build());

        assertThat(result.requireOutput()).isEqualTo(new LayersChanged(2, 1));
        final TileMap after = stored(result);
        final Layer ground = after.head().layer("ground").orElseThrow();
        assertThat(ground.name()).isEqualTo("Earth");
        assertThat(ground.visible()).isFalse();
        assertThat(ground.opacity()).isEqualTo(0.5);
        assertThat(ground.tintColor()).contains("#80ff0000");
        assertThat(ground.offsetX()).isZero();
        assertThat(after.head().layer("decoration").orElseThrow().locked()).isTrue();
        assertThat(after.tilesOf("ground")).isEqualTo(MapFixtures.village().content().tilesOf("ground"));
    }

    @Test
    @DisplayName("a call that changes nothing proposes no edit")
    void changesNothing() {
        final ToolRunResult<LayersChanged> result = change(LayerChangeBuilder.of("ground").visible(true).build());
        assertThat(result.requireOutput()).isEqualTo(new LayersChanged(0, 1));
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("moves a layer above, below or into another, with its cells, and leaves a move in place unchanged")
    void moves() {
        final ToolRunResult<LayersChanged> above = change(LayerChangeBuilder.of("ground").moveAbove("walk").build());
        final TileMap moved = stored(above);
        assertThat(moved.head().layers()).extracting(Layer::id)
                .containsExactly("terrain", "objects", "locked", "walk", "ground");
        assertThat(moved.head().layer("terrain").orElseThrow().layers()).extracting(Layer::id)
                .containsExactly("decoration");
        assertThat(moved.tilesOf("ground")).isEqualTo(MapFixtures.village().content().tilesOf("ground"));

        final ToolRunResult<LayersChanged> below = change(LayerChangeBuilder.of("walk").moveBelow("terrain").build());
        assertThat(stored(below).head().layers()).extracting(Layer::id)
                .containsExactly("walk", "terrain", "objects", "locked");

        final ToolRunResult<LayersChanged> into = change(LayerChangeBuilder.of("objects").moveInto("terrain")
                .build());
        assertThat(stored(into).head().layer("terrain").orElseThrow().layers()).extracting(Layer::id)
                .containsExactly("ground", "decoration", "objects");

        final ToolRunResult<LayersChanged> same = change(LayerChangeBuilder.of("ground").moveBelow("decoration")
                .build());
        assertThat(same.requireOutput()).isEqualTo(new LayersChanged(0, 1));
    }

    @Test
    @DisplayName("refuses a move into the layer itself, with two places, or into a non-group")
    void refusesBadMoves() {
        assertThat(change(LayerChangeBuilder.of("terrain").moveInto("terrain").build()).failure())
                .contains("itself");
        assertThat(change(LayerChangeBuilder.of("terrain").moveAbove("ground").build()).failure())
                .contains("itself");
        assertThat(change(LayerChangeBuilder.of("ground").moveAbove("walk").moveInto("terrain").build()).failure())
                .contains("more than one");
        assertThat(change(LayerChangeBuilder.of("ground").moveInto("walk").build()).failure()).contains("group");
        assertThat(change(LayerChangeBuilder.of("gone").visible(false).build()).failure()).contains("no layer gone");
        assertThat(change().failure()).contains("no layers");
    }

    @Test
    @DisplayName("refuses a bad tint and a bad opacity, and clears a tint given empty")
    void checksValues() {
        assertThat(change(LayerChangeBuilder.of("ground").tint("red").build()).failure()).contains("no color");
        assertThat(change(LayerChangeBuilder.of("ground").name("  ").build()).failure()).contains("blank");
        assertThat(add(new AddLayer(MapFixtures.VILLAGE, NewLayerKind.TILES, Optional.of(" "), Optional.empty(),
                Optional.empty())).failure()).contains("blank");
        assertThat(change(LayerChangeBuilder.of("ground").opacity(2.0).build()).failure()).isNotNull();
        final ToolRunResult<LayersChanged> tinted = change(LayerChangeBuilder.of("ground").tint("#ff0000").build());
        final ProjectDocument<TileMap> withTint = MapFixtures.with(MapFixtures.village(), stored(tinted));
        final ToolRunResult<LayersChanged> cleared = MAPS.tool(MapAgent.LAYERS_CHANGE).documents(withTint)
                .call(new ChangeLayers(MapFixtures.VILLAGE, List.of(LayerChangeBuilder.of("ground").tint("")
                        .build())));
        assertThat(stored(cleared).head().layer("ground").orElseThrow().tintColor()).isEmpty();
    }

    @Test
    @DisplayName("a locked layer may be shown, hidden or locked, but not unlocked, renamed, moved or tinted")
    void respectsLocks() {
        final ToolRunResult<LayersChanged> hidden = change(LayerChangeBuilder.of("locked").visible(false).build());
        assertThat(stored(hidden).head().layer("locked").orElseThrow().visible()).isFalse();
        assertThat(change(LayerChangeBuilder.of("locked").locked(false).build()).failure())
                .contains("only a person unlocks");
        assertThat(change(LayerChangeBuilder.of("locked").name("Mine").build()).failure()).contains("locked");
        assertThat(change(LayerChangeBuilder.of("locked").moveAbove("walk").build()).failure()).contains("locked");
        assertThat(change(LayerChangeBuilder.of("locked").opacity(0.3).build()).failure()).contains("locked");
        assertThat(change(LayerChangeBuilder.of("ground").moveAbove("locked").build()).failure()).isNull();

        final ProjectDocument<TileMap> lockedGroup = lockedTerrain();
        assertThat(changeIn(lockedGroup, LayerChangeBuilder.of("ground").name("Mine").build()).failure())
                .contains("locked");
        assertThat(changeIn(lockedGroup, LayerChangeBuilder.of("walk").moveInto("terrain").build()).failure())
                .contains("locked");
        assertThat(changeIn(lockedGroup, LayerChangeBuilder.of("walk").moveAbove("ground").build()).failure())
                .contains("locked");
    }

    @Test
    @DisplayName("all or nothing: a refused change in a call leaves the earlier ones unmade")
    void allOrNothing() {
        final ToolRunResult<LayersChanged> result = change(LayerChangeBuilder.of("ground").name("Earth").build(),
                LayerChangeBuilder.of("locked").locked(false).build());
        assertThat(result.failure()).isNotNull();
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("removing a layer takes its cells out of the map, keeps them stored, and undoing brings them back")
    void removesTiles() {
        final ToolRunResult<LayerRemoved> result = remove("ground");

        assertThat(result.requireOutput().removed()).containsExactly("ground");
        final TileMap after = stored(result);
        assertThat(after.head().layer("ground")).isEmpty();
        assertThat(after.tilesOf("ground")).isEmpty();
        assertThat(after.tilesOf("decoration")).isEqualTo(MapFixtures.village().content().tilesOf("decoration"));
        final JsonNode parts = result.applied().json(VILLAGE).path("parts");
        assertThat(names(parts)).anyMatch(name -> name.startsWith(MapApi.TILES.name() + "/ground"));

        final TileMap undone = undo(result);
        assertThat(undone).isEqualTo(village());
    }

    @Test
    @DisplayName("removing a group takes every layer in it, and removing an object layer takes its objects")
    void removesGroupsAndObjects() {
        final ToolRunResult<LayerRemoved> group = remove("terrain");
        assertThat(group.requireOutput().removed()).containsExactly("terrain", "ground", "decoration");
        final TileMap withoutTerrain = stored(group);
        assertThat(withoutTerrain.tiles()).doesNotContainKeys("ground", "decoration");
        assertThat(withoutTerrain.head().allLayers()).extracting(Layer::id)
                .containsExactly("objects", "locked", "walk");
        assertThat(undo(group)).isEqualTo(village());

        final ToolRunResult<LayerRemoved> objects = remove("objects");
        assertThat(stored(objects).objectsOf("objects")).isEmpty();
        assertThat(undo(objects)).isEqualTo(village());
    }

    @Test
    @DisplayName("refuses to remove a locked layer, a layer in a locked group, a group with a locked layer, or none")
    void refusesLockedRemovals() {
        assertThat(remove("locked").failure()).contains("locked");
        assertThat(remove("gone").failure()).contains("no layer gone");
        final ProjectDocument<TileMap> lockedGroup = lockedTerrain();
        assertThat(MAPS.tool(MapAgent.LAYER_REMOVE).documents(lockedGroup)
                .call(new RemoveLayer(MapFixtures.VILLAGE, "ground")).failure()).contains("locked");
        assertThat(MAPS.tool(MapAgent.LAYER_REMOVE).documents(lockedGroup)
                .call(new RemoveLayer(MapFixtures.VILLAGE, "terrain")).failure()).contains("locked");
        final ToolRunResult<LayersChanged> lockedInside = change(LayerChangeBuilder.of("decoration").locked(true)
                .build());
        final ProjectDocument<TileMap> inside = MapFixtures.with(MapFixtures.village(), stored(lockedInside));
        assertThat(MAPS.tool(MapAgent.LAYER_REMOVE).documents(inside)
                .call(new RemoveLayer(MapFixtures.VILLAGE, "terrain")).failure()).contains("the group terrain");
    }

    @Test
    @DisplayName("an agent's generic change of the head keeps a person's lock as the layer tools do")
    void genericChangesKeepLocks() {
        final JsonNode village = headJson(MapFixtures.village().content());
        final JsonNode lockedTerrain = headJson(lockedTerrain().content());

        assertThat(rule(village, edited(village, "locked", layer -> layer.put("locked", false))))
                .as("unlocking").hasValueSatisfying(reason -> assertThat(reason).contains("only a person unlocks"));
        assertThat(rule(village, edited(village, "locked", layer -> layer.put("name", "Mine"))))
                .as("renaming").hasValueSatisfying(reason -> assertThat(reason).contains("locked"));
        assertThat(rule(village, edited(village, "locked", layer -> layer.put("opacity", 0.3))))
                .as("fading").isPresent();
        assertThat(rule(village, edited(village, "locked", layer -> layer.put("visible", false))))
                .as("hiding is allowed").isEmpty();
        assertThat(rule(village, edited(village, "walk", layer -> layer.put("locked", true))))
                .as("locking is allowed").isEmpty();
        assertThat(rule(village, edited(village, "walk", layer -> layer.put("name", "Paths"))))
                .as("an unlocked layer changes freely").isEmpty();
        assertThat(rule(village, moved(village, "locked", null)))
                .as("moving into a group").hasValueSatisfying(reason -> assertThat(reason).contains("locked"));

        assertThat(rule(lockedTerrain, edited(lockedTerrain, "terrain", layer -> layer.put("locked", false))))
                .as("unlocking the group").hasValueSatisfying(reason -> assertThat(reason)
                        .contains("only a person unlocks"));
        assertThat(rule(lockedTerrain, edited(lockedTerrain, "ground", layer -> layer.put("name", "Mine"))))
                .as("renaming inside a locked group").isPresent();
        assertThat(rule(lockedTerrain, edited(lockedTerrain, "ground", layer -> layer.put("visible", false))))
                .as("hiding inside a locked group is allowed").isEmpty();
        assertThat(rule(lockedTerrain, moved(lockedTerrain, "ground", "top")))
                .as("moving out of a locked group").hasValueSatisfying(reason -> assertThat(reason)
                        .contains("locked"));
        assertThat(rule(lockedTerrain, moved(lockedTerrain, "walk", null)))
                .as("moving into a locked group").hasValueSatisfying(reason -> assertThat(reason)
                        .contains("locked"));
        final ObjectNode reordered = (ObjectNode) lockedTerrain.deepCopy();
        final ArrayNode inside = (ArrayNode) find(reordered, "terrain").get("layers");
        inside.insert(0, inside.remove(1));
        assertThat(rule(lockedTerrain, reordered)).as("reordering inside a locked group").isPresent();
        assertThat(rule(lockedTerrain, edited(lockedTerrain, "walk", layer -> layer.put("name", "Paths"))))
                .as("a layer outside the group changes freely").isEmpty();
    }

    @Test
    @DisplayName("the map names every layer with its kind, so a kind change counts as a dropped layer")
    void layersCarryKinds() {
        final JsonNode village = headJson(MapFixtures.village().content());
        final Map<String, Object> kinds = MapModule.MAP_PARTS.layersOf(village).orElseThrow();
        assertThat(kinds).containsEntry("ground", LayerKind.TILES).containsEntry("objects", LayerKind.OBJECTS)
                .containsEntry("terrain", LayerKind.GROUP).containsKeys("decoration", "locked", "walk");
        final Map<String, Object> flipped = MapModule.MAP_PARTS.layersOf(edited(village, "objects",
                layer -> layer.put("kind", "IMAGE"))).orElseThrow();
        assertThat(flipped.get("objects")).isNotEqualTo(kinds.get("objects"));
    }

    @Test
    @DisplayName("removing the layer with the highest Tiled id under a stale counter never hands that id out again")
    void removalAdvancesTheTiledCounter() {
        final ObjectNode json = (ObjectNode) MapModule.MAP_PARTS.wholeCodec().encodeStart(JsonNodeOps.INSTANCE,
                MapFixtures.village().content()).getOrThrow(AssertionError::new);
        ((ObjectNode) json.get("head")).put("nextLayerId", 1);
        final TileMap stale = MapModule.MAP_PARTS.wholeCodec().parse(JsonNodeOps.INSTANCE, json)
                .getOrThrow(AssertionError::new);
        final Layer highest = stale.head().allLayers().stream().max(Comparator.comparingInt(Layer::tmxId))
                .orElseThrow();
        final ToolRunResult<LayerRemoved> removed = MAPS.tool(MapAgent.LAYER_REMOVE)
                .documents(MapFixtures.with(MapFixtures.village(), stale))
                .call(new RemoveLayer(MapFixtures.VILLAGE, highest.id()));
        assertThat(removed.failure()).isNull();
        assertThat(stored(removed).head().nextLayerId()).isGreaterThan(highest.tmxId());
    }

    /**
     * The seeds of the model-based test.
     *
     * @return the seeds; three in the gate, all with {@code -Dparison.seeds=all}
     */
    @NotNull
    static LongStream seeds() {
        final long[] all = {5, 17, 29, 83, 131, 257, 389, 521, 677, 811};
        final String run = System.getProperty("parison.seeds", "");
        return switch (run) {
            case "", "gate" -> LongStream.of(all).limit(3);
            case "all" -> LongStream.of(all);
            default -> throw new IllegalStateException("parison.seeds is \"" + run + "\"; it must be gate or all");
        };
    }

    @ParameterizedTest(name = "seed {0}")
    @DisplayName("random adds, changes, moves and removals never lose a layer, a cell or an object they do not name")
    @MethodSource("seeds")
    void sequencesKeepTheInvariants(final long seed) {
        final Random random = new Random(seed);
        final TileMap original = village();
        ProjectDocument<TileMap> current = MapFixtures.with(MapFixtures.village(), original);
        for (int step = 0; step < 40; step++) {
            final String label = "seed " + seed + " step " + step;
            final TileMap before = current.content();
            final List<String> ids = before.head().allLayers().stream().map(Layer::id).toList();
            final String some = ids.get(random.nextInt(ids.size()));
            final String other = ids.get(random.nextInt(ids.size()));
            final ToolRunResult<?> result = switch (random.nextInt(4)) {
                case 0 -> MAPS.tool(MapAgent.LAYER_ADD).documents(current).call(new AddLayer(MapFixtures.VILLAGE,
                        LAYER_KINDS.get(random.nextInt(LAYER_KINDS.size())), Optional.empty(),
                        random.nextBoolean() ? Optional.of(some) : Optional.empty(), Optional.empty()));
                case 1 -> MAPS.tool(MapAgent.LAYERS_CHANGE).documents(current).call(new ChangeLayers(
                        MapFixtures.VILLAGE, List.of(LayerChangeBuilder.of(some).visible(random.nextBoolean())
                        .opacity(random.nextInt(11) / 10.0).build())));
                case 2 -> MAPS.tool(MapAgent.LAYERS_CHANGE).documents(current).call(new ChangeLayers(
                        MapFixtures.VILLAGE, List.of(random.nextBoolean()
                        ? LayerChangeBuilder.of(some).moveAbove(other).build()
                        : LayerChangeBuilder.of(some).moveInto(other).build())));
                default -> MAPS.tool(MapAgent.LAYER_REMOVE).documents(current)
                        .call(new RemoveLayer(MapFixtures.VILLAGE, some));
            };
            if (result.failed() || result.edits().isEmpty()) {
                assertThat(result.edits()).as(label).isEmpty();
                continue;
            }
            final TileMap after = stored(result);
            final Set<String> kept = new HashSet<>(after.head().allLayers().stream().map(Layer::id).toList());
            assertThat(kept).as(label + ": ids stay unique").hasSize(after.head().allLayers().size());
            for (final Layer layer : before.head().allLayers()) {
                if (kept.contains(layer.id())) {
                    assertThat(after.tilesOf(layer.id())).as(label + " cells of " + layer.id())
                            .isEqualTo(before.tilesOf(layer.id()));
                    assertThat(after.objectsOf(layer.id())).as(label + " objects of " + layer.id())
                            .isEqualTo(before.objectsOf(layer.id()));
                    assertThat(after.dataOf(layer.id())).as(label + " data of " + layer.id())
                            .isEqualTo(before.dataOf(layer.id()));
                }
                if (before.head().layer(layer.id()).orElseThrow().locked()) {
                    assertThat(kept).as(label + ": a locked layer stays").contains(layer.id());
                }
            }
            assertThat(undo(result)).as(label + ": undo").isEqualTo(before);
            current = MapFixtures.with(current, after);
        }
        for (final Layer layer : original.head().allLayers()) {
            if (layer.locked()) {
                assertThat(current.content().head().layer(layer.id())).as("locked " + layer.id()).isPresent();
            }
        }
    }

    /**
     * Calls the add tool on the village.
     *
     * @param input the input
     * @return the result
     */
    @NotNull
    private static ToolRunResult<LayerAdded> add(@NotNull final AddLayer input) {
        return MAPS.tool(MapAgent.LAYER_ADD).documents(MapFixtures.village()).call(input);
    }

    /**
     * Calls the change tool on the village.
     *
     * @param changes the changes
     * @return the result
     */
    @NotNull
    private static ToolRunResult<LayersChanged> change(@NotNull final LayerChange... changes) {
        return changeIn(MapFixtures.village(), changes);
    }

    /**
     * Calls the change tool on a map.
     *
     * @param map     the map
     * @param changes the changes
     * @return the result
     */
    @NotNull
    private static ToolRunResult<LayersChanged> changeIn(@NotNull final ProjectDocument<TileMap> map,
                                                         @NotNull final LayerChange... changes) {
        return MAPS.tool(MapAgent.LAYERS_CHANGE).documents(map).call(new ChangeLayers(MapFixtures.VILLAGE,
                List.of(changes)));
    }

    /**
     * Calls the remove tool on the village.
     *
     * @param layer the layer
     * @return the result
     */
    @NotNull
    private static ToolRunResult<LayerRemoved> remove(@NotNull final String layer) {
        return MAPS.tool(MapAgent.LAYER_REMOVE).documents(MapFixtures.village())
                .call(new RemoveLayer(MapFixtures.VILLAGE, layer));
    }

    /**
     * Returns the map a call stores.
     *
     * @param result the result
     * @return the map
     */
    @NotNull
    private static TileMap stored(@NotNull final ToolRunResult<?> result) {
        return result.applied().assertStored().document(MapApi.MAP, VILLAGE);
    }

    /**
     * Undoes a call as the agent's undo does: every edit's value goes back to its base, the parts as stored.
     *
     * @param result the result
     * @return the map after the undo
     */
    @NotNull
    private static TileMap undo(@NotNull final ToolRunResult<?> result) {
        final ObjectNode json = (ObjectNode) result.applied().assertStored().json(VILLAGE);
        final ObjectNode head = (ObjectNode) json.get("head");
        for (final Edit edit : result.edits()) {
            final Edit.PathEdit path = (Edit.PathEdit) edit;
            final String text = path.path().toString();
            assertThat(text).startsWith("/head/");
            head.set(text.substring("/head/".length()), Objects.requireNonNull(path.base()).deepCopy());
        }
        return MapModule.MAP_PARTS.wholeCodec().parse(JsonNodeOps.INSTANCE, json).getOrThrow(AssertionError::new);
    }

    /**
     * Returns the village as the store gives it back: every tile layer of the head with its grid.
     *
     * @return the village's map
     */
    @NotNull
    private static TileMap village() {
        final JsonNode json = MapModule.MAP_PARTS.wholeCodec().encodeStart(JsonNodeOps.INSTANCE,
                MapFixtures.village().content()).getOrThrow(AssertionError::new);
        return MapModule.MAP_PARTS.wholeCodec().parse(JsonNodeOps.INSTANCE, json).getOrThrow(AssertionError::new);
    }

    /**
     * Lists the field names of a JSON object.
     *
     * @param node the object
     * @return its names
     */
    @NotNull
    private static List<String> names(@NotNull final JsonNode node) {
        final List<String> names = new ArrayList<>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    /**
     * Returns the village with its terrain group locked.
     *
     * @return the map
     */
    @NotNull
    private static ProjectDocument<TileMap> lockedTerrain() {
        final ToolRunResult<LayersChanged> locked = change(LayerChangeBuilder.of("terrain").locked(true).build());
        return MapFixtures.with(MapFixtures.village(), stored(locked));
    }

    /**
     * Encodes a map's head as the map stores it.
     *
     * @param map the map
     * @return the head's JSON form
     */
    @NotNull
    private static JsonNode headJson(@NotNull final TileMap map) {
        return MapModule.MAP_PARTS.headCodec().encodeStart(JsonNodeOps.INSTANCE, map.head())
                .getOrThrow(AssertionError::new);
    }

    /**
     * Runs the map's rule for an agent's generic change of a head.
     *
     * @param before the head before
     * @param after  the head after
     * @return the refusal, or empty if the change passes
     */
    @NotNull
    private static Optional<String> rule(@NotNull final JsonNode before, @NotNull final JsonNode after) {
        return MapModule.MAP_PARTS.checkAgentHead(before, after);
    }

    /**
     * Returns a copy of a head with one layer's JSON changed.
     *
     * @param head   the head
     * @param id     the layer's id
     * @param change changes the layer's JSON in place
     * @return the copy
     */
    @NotNull
    private static JsonNode edited(@NotNull final JsonNode head, @NotNull final String id,
                                   @NotNull final Consumer<ObjectNode> change) {
        final ObjectNode copy = (ObjectNode) head.deepCopy();
        change.accept(find(copy, id));
        return copy;
    }

    /**
     * Returns a copy of a head with a layer moved to the end of the top layers or into the group {@code terrain}.
     *
     * @param head  the head
     * @param id    the layer's id
     * @param where {@code "top"} for the top layers, {@code null} for the group {@code terrain}
     * @return the copy
     */
    @NotNull
    private static JsonNode moved(@NotNull final JsonNode head, @NotNull final String id,
                                  @Nullable final String where) {
        final ObjectNode copy = (ObjectNode) head.deepCopy();
        final ObjectNode layer = find(copy, id);
        detach((ArrayNode) copy.get("layers"), id);
        if ("top".equals(where)) {
            ((ArrayNode) copy.get("layers")).add(layer);
        } else {
            ((ArrayNode) find(copy, "terrain").get("layers")).add(layer);
        }
        return copy;
    }

    /**
     * Finds a layer's JSON anywhere in a head.
     *
     * @param head the head
     * @param id   the layer's id
     * @return the layer's JSON
     */
    @NotNull
    private static ObjectNode find(@NotNull final JsonNode head, @NotNull final String id) {
        final ObjectNode found = findIn(head.path("layers"), id);
        assertThat(found).as("layer " + id).isNotNull();
        return found;
    }

    /**
     * Finds a layer's JSON in a list of layers or the groups in it.
     *
     * @param layers the list
     * @param id     the layer's id
     * @return the layer's JSON, or {@code null} if it is not there
     */
    @Nullable
    private static ObjectNode findIn(@NotNull final JsonNode layers, @NotNull final String id) {
        for (final JsonNode layer : layers) {
            if (layer.path("id").asString().equals(id)) {
                return (ObjectNode) layer;
            }
            final ObjectNode inside = findIn(layer.path("layers"), id);
            if (inside != null) {
                return inside;
            }
        }
        return null;
    }

    /**
     * Takes a layer out of a list of layers or the groups in it.
     *
     * @param layers the list
     * @param id     the layer's id
     */
    private static void detach(@NotNull final ArrayNode layers, @NotNull final String id) {
        for (int i = 0; i < layers.size(); i++) {
            if (layers.get(i).path("id").asString().equals(id)) {
                layers.remove(i);
                return;
            }
            if (layers.get(i).get("layers") instanceof final ArrayNode inside) {
                detach(inside, id);
            }
        }
    }

    /**
     * Builds a layer change with only some values given.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LayerChangeBuilder {

        /**
         * The layer.
         */
        @NotNull
        private final String layer;

        /**
         * The new name.
         */
        @NotNull
        private Optional<String> name = Optional.empty();

        /**
         * The new visibility.
         */
        @NotNull
        private Optional<Boolean> visible = Optional.empty();

        /**
         * The new lock.
         */
        @NotNull
        private Optional<Boolean> locked = Optional.empty();

        /**
         * The new opacity.
         */
        @NotNull
        private Optional<Double> opacity = Optional.empty();

        /**
         * The new tint.
         */
        @NotNull
        private Optional<String> tint = Optional.empty();

        /**
         * The layer to move above.
         */
        @NotNull
        private Optional<String> above = Optional.empty();

        /**
         * The layer to move below.
         */
        @NotNull
        private Optional<String> below = Optional.empty();

        /**
         * The group to move into.
         */
        @NotNull
        private Optional<String> into = Optional.empty();

        /**
         * Starts a change of a layer.
         *
         * @param layer the layer
         */
        private LayerChangeBuilder(@NotNull final String layer) {
            this.layer = layer;
        }

        /**
         * Starts a change of a layer.
         *
         * @param layer the layer
         * @return the builder
         */
        @NotNull
        static LayerChangeBuilder of(@NotNull final String layer) {
            return new LayerChangeBuilder(layer);
        }

        /**
         * Sets the name.
         *
         * @param value the name
         * @return this builder
         */
        @NotNull
        LayerChangeBuilder name(@NotNull final String value) {
            this.name = Optional.of(value);
            return this;
        }

        /**
         * Sets the visibility.
         *
         * @param value the visibility
         * @return this builder
         */
        @NotNull
        LayerChangeBuilder visible(final boolean value) {
            this.visible = Optional.of(value);
            return this;
        }

        /**
         * Sets the lock.
         *
         * @param value the lock
         * @return this builder
         */
        @NotNull
        LayerChangeBuilder locked(final boolean value) {
            this.locked = Optional.of(value);
            return this;
        }

        /**
         * Sets the opacity.
         *
         * @param value the opacity
         * @return this builder
         */
        @NotNull
        LayerChangeBuilder opacity(final double value) {
            this.opacity = Optional.of(value);
            return this;
        }

        /**
         * Sets the tint.
         *
         * @param value the tint, empty for none
         * @return this builder
         */
        @NotNull
        LayerChangeBuilder tint(@NotNull final String value) {
            this.tint = Optional.of(value);
            return this;
        }

        /**
         * Moves the layer above another.
         *
         * @param value the other layer
         * @return this builder
         */
        @NotNull
        LayerChangeBuilder moveAbove(@NotNull final String value) {
            this.above = Optional.of(value);
            return this;
        }

        /**
         * Moves the layer below another.
         *
         * @param value the other layer
         * @return this builder
         */
        @NotNull
        LayerChangeBuilder moveBelow(@NotNull final String value) {
            this.below = Optional.of(value);
            return this;
        }

        /**
         * Moves the layer into a group.
         *
         * @param value the group
         * @return this builder
         */
        @NotNull
        LayerChangeBuilder moveInto(@NotNull final String value) {
            this.into = Optional.of(value);
            return this;
        }

        /**
         * Builds the change.
         *
         * @return the change
         */
        @NotNull
        LayerChange build() {
            return new LayerChange(this.layer, this.name, Optional.empty(), this.visible, this.locked, this.opacity,
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), this.tint, this.above,
                    this.below, this.into);
        }
    }
}
