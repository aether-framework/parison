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

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.agent.MapReader.OpenMap;
import de.splatgames.parison.map.api.agent.LayerWriting.AddLayer;
import de.splatgames.parison.map.api.agent.LayerWriting.ChangeLayers;
import de.splatgames.parison.map.api.agent.LayerWriting.LayerAdded;
import de.splatgames.parison.map.api.agent.LayerWriting.LayerChange;
import de.splatgames.parison.map.api.agent.LayerWriting.LayerRemoved;
import de.splatgames.parison.map.api.agent.LayerWriting.LayersChanged;
import de.splatgames.parison.map.api.agent.LayerWriting.NewLayerKind;
import de.splatgames.parison.map.api.agent.LayerWriting.RemoveLayer;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.layer.TileData;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The layer tools: adding a layer, changing and moving layers, and removing a layer with what it holds, as the layers
 * panel of the map editor does.
 *
 * <p>Each call works on the map's head as it is stored when the call runs and proposes its result as one edit of the
 * head's layer tree, together with the next Tiled layer id where a layer is added. The edit names the whole tree it
 * read as its base, so a tree that someone changed in the meantime refuses the call rather than losing their change,
 * and the agent's undo puts back exactly the tree it replaced. Cells and objects are stored apart from the head under
 * their layer's id: a removed layer takes them out of the map, and the undo that brings the layer back brings them
 * back with it, as the editor's undo does.
 *
 * <p>A layer that is locked, by itself or by a group around it, keeps what a person set: an agent may show or hide it
 * and may lock it, but may not rename, move, unlock or remove it, nor put a layer into a locked group or remove a
 * group that holds a locked layer. {@link LayerLocks} holds that rule, for these tools and for an agent's generic
 * change of the head alike.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LayerTools {

    /**
     * The path of the head's layer tree.
     */
    @NotNull
    private static final DocumentPath LAYERS = DocumentPath.ROOT.property("head").property("layers");

    /**
     * The path of the head's next Tiled layer id.
     */
    @NotNull
    private static final DocumentPath NEXT_LAYER_ID = DocumentPath.ROOT.property("head").property("nextLayerId");

    /**
     * A tint as Tiled writes it: {@code #RRGGBB} or {@code #AARRGGBB}.
     */
    @NotNull
    private static final Pattern TINT = Pattern.compile("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})");

    /**
     * Prevents instantiation; the class only holds the tools.
     */
    private LayerTools() {
    }

    /**
     * Adds an empty layer: above a layer in its group, at the top of a group, or at the top of the map.
     *
     * @param call the call
     * @return the new layer, and the edit of the head
     * @throws ToolFailure if the map or a named layer is not there, both places are named, the group is no group or is
     *                     locked, or the name is blank where one is given
     */
    @NotNull
    public static ToolResult<LayerAdded> add(@NotNull final ToolCall<AddLayer> call) throws ToolFailure {
        final AddLayer input = call.input();
        final OpenMap map = MapReader.of(call).open(input.map());
        final MapHead head = map.head();
        final LayerTree tree = new LayerTree(head);
        if (input.above().isPresent() && input.into().isPresent()) {
            throw new ToolFailure("Name either above or into, not both");
        }
        final Place place;
        if (input.above().isPresent()) {
            final Place below = place(head.layers(), null, input.above().get())
                    .orElseThrow(() -> noLayer(input.above().get()));
            place = new Place(below.parent(), below.index() + 1);
        } else if (input.into().isPresent()) {
            final Layer group = tree.require(input.into().get(), LayerKind.GROUP);
            place = new Place(group.id(), group.layers().size());
        } else {
            place = new Place(null, head.layers().size());
        }
        if (place.parent() != null && tree.locked(place.parent())) {
            throw new ToolFailure("The group " + label(tree.require(place.parent(), LayerKind.GROUP)) + " is locked; "
                    + "a person unlocks it in the map before anyone may add layers to it");
        }
        final LayerKind kind = switch (input.kind()) {
            case TILES -> LayerKind.TILES;
            case OBJECTS -> LayerKind.OBJECTS;
            case IMAGE -> LayerKind.IMAGE;
            case GROUP -> LayerKind.GROUP;
        };
        if (input.name().isPresent() && input.name().get().isBlank()) {
            throw new ToolFailure("A layer's name is not blank; leave it out for the editor's name");
        }
        final String name = input.name().orElseGet(() -> defaultName(input.kind(), tree));
        final int tmxId = nextTmxId(head);
        final Layer layer = newLayer(head, kind, StableIds.next(), tmxId, name);
        final List<Layer> layers = insert(head.layers(), place, layer);
        final ToolEdits edits = call.edits();
        propose(edits, map, head, layers, tmxId + 1);
        return ToolResult.of(new LayerAdded(layer.id(), tmxId, name), edits);
    }

    /**
     * Changes settings of layers and moves them, each change in the order given, as one edit.
     *
     * @param call the call
     * @return how many changes the call makes, and the edit of the head
     * @throws ToolFailure if the call names no change, a layer is not there, a change of a locked layer goes beyond
     *                     showing, hiding or locking it, a move names more than one place or a place inside the layer,
     *                     a name is blank, or a value is out of its range
     */
    @NotNull
    public static ToolResult<LayersChanged> change(@NotNull final ToolCall<ChangeLayers> call) throws ToolFailure {
        final ChangeLayers input = call.input();
        if (input.changes().isEmpty()) {
            throw new ToolFailure("The call names no layers to change");
        }
        final OpenMap map = MapReader.of(call).open(input.map());
        final MapHead head = map.head();
        List<Layer> layers = head.layers();
        int changed = 0;
        for (final LayerChange change : input.changes()) {
            final List<Layer> next = changed(head, layers, change);
            if (next.equals(layers)) {
                continue;
            }
            layers = next;
            changed++;
        }
        final ToolEdits edits = call.edits();
        if (changed > 0) {
            propose(edits, map, head, layers, head.nextLayerId());
        }
        return ToolResult.of(new LayersChanged(changed, input.changes().size() - changed), edits);
    }

    /**
     * Removes a layer, a group with the layers it holds, together with their cells and objects.
     *
     * @param call the call
     * @return the ids of the layers removed, and the edit of the head
     * @throws ToolFailure if the map or the layer is not there, or the layer, a group around it or a layer it holds is
     *                     locked
     */
    @NotNull
    public static ToolResult<LayerRemoved> remove(@NotNull final ToolCall<RemoveLayer> call) throws ToolFailure {
        final RemoveLayer input = call.input();
        final OpenMap map = MapReader.of(call).open(input.map());
        final MapHead head = map.head();
        final LayerTree tree = new LayerTree(head);
        final Layer layer = tree.require(input.layer(), LayerKind.values());
        final List<String> removed = new ArrayList<>();
        collect(layer, removed);
        for (final String id : removed) {
            if (tree.locked(id)) {
                throw new ToolFailure("The layer " + label(tree.require(id, LayerKind.values())) + " is locked; a "
                        + "person unlocks it in the map before anyone may remove "
                        + (id.equals(layer.id()) ? "it" : "the group " + label(layer)));
            }
        }
        final ToolEdits edits = call.edits();
        propose(edits, map, head, without(head.layers(), layer.id()), head.nextLayerId());
        return ToolResult.of(new LayerRemoved(List.copyOf(removed)), edits);
    }

    /**
     * Applies one change to a layer tree.
     *
     * @param head   the head as read, which gives the walk its settings
     * @param layers the tree before the change
     * @param change the change
     * @return the tree after it; equal to {@code layers} if the change asks for what the layer already is
     * @throws ToolFailure if the change is refused
     */
    @NotNull
    @Unmodifiable
    private static List<Layer> changed(@NotNull final MapHead head,
                                       @NotNull final List<Layer> layers,
                                       @NotNull final LayerChange change) throws ToolFailure {
        final LayerTree tree = new LayerTree(withTree(head, layers, head.nextLayerId()));
        final Layer before = tree.require(change.layer(), LayerKind.values());
        final boolean locked = tree.locked(before.id());
        if (change.name().isPresent() && change.name().get().isBlank()) {
            throw new ToolFailure("The new name of " + label(before) + " is blank; a layer keeps a name");
        }
        if (change.locked().isPresent() && !change.locked().get() && before.locked()) {
            throw new ToolFailure("The layer " + label(before) + " is locked; only a person unlocks it in the map");
        }
        final Optional<String> tint = change.tintColor().map(String::strip);
        if (tint.isPresent() && !tint.get().isEmpty() && !TINT.matcher(tint.get()).matches()) {
            throw new ToolFailure("The tint \"" + tint.get() + "\" of " + label(before) + " is no color; write "
                    + "#RRGGBB or #AARRGGBB, or leave it empty for none");
        }
        final Layer after;
        try {
            after = new Layer(before.id(), before.tmxId(), before.kind(), change.name().orElse(before.name()),
                    change.className().orElse(before.className()), before.width(), before.height(),
                    change.visible().orElse(before.visible()), change.locked().orElse(before.locked()),
                    change.opacity().orElse(before.opacity()),
                    tint.isPresent() ? tint.filter(text -> !text.isEmpty()) : before.tintColor(),
                    change.offsetX().orElse(before.offsetX()), change.offsetY().orElse(before.offsetY()),
                    change.parallaxX().orElse(before.parallaxX()), change.parallaxY().orElse(before.parallaxY()),
                    before.mode(), before.properties(), before.data(), before.color(), before.drawOrder(),
                    before.image(), before.repeatX(), before.repeatY(), before.layers(), before.spec(),
                    before.variant(), before.form());
        } catch (final IllegalArgumentException invalid) {
            throw new ToolFailure("The layer " + label(before) + " cannot be changed so: " + invalid.getMessage());
        }
        final Optional<Place> target = target(layers, tree, before, change);
        if (locked) {
            final Layer shownOrLocked = new Layer(before.id(), before.tmxId(), before.kind(), before.name(),
                    before.className(), before.width(), before.height(), after.visible(), after.locked(),
                    before.opacity(), before.tintColor(), before.offsetX(), before.offsetY(), before.parallaxX(),
                    before.parallaxY(), before.mode(), before.properties(), before.data(), before.color(),
                    before.drawOrder(), before.image(), before.repeatX(), before.repeatY(), before.layers(),
                    before.spec(), before.variant(), before.form());
            if (!shownOrLocked.equals(after) || target.isPresent()) {
                throw new ToolFailure("The layer " + label(before) + " is locked; an agent may only show, hide or "
                        + "lock it until a person unlocks it in the map");
            }
        }
        final List<Layer> replaced = replace(layers, before.id(), ignored -> after);
        if (target.isEmpty()) {
            return replaced;
        }
        final List<Layer> taken = without(replaced, before.id());
        final Place place = target.get();
        final Optional<Place> was = place(layers, null, before.id());
        if (was.isPresent() && Objects.equals(was.get().parent(), place.parent())
                && was.get().index() == place.index()) {
            return replaced;
        }
        return insert(taken, place, after);
    }

    /**
     * Returns where a change moves a layer, counted in the tree without the layer.
     *
     * @param layers the tree
     * @param tree   the same tree, walked
     * @param layer  the layer that moves
     * @param change the change
     * @return the place, or empty if the change moves nothing
     * @throws ToolFailure if more than one place is named, a named layer is not there or lies inside the layer, the
     *                     group is no group or is locked
     */
    @NotNull
    private static Optional<Place> target(@NotNull final List<Layer> layers,
                                          @NotNull final LayerTree tree,
                                          @NotNull final Layer layer,
                                          @NotNull final LayerChange change) throws ToolFailure {
        final int named = (change.moveAbove().isPresent() ? 1 : 0) + (change.moveBelow().isPresent() ? 1 : 0)
                + (change.moveInto().isPresent() ? 1 : 0);
        if (named == 0) {
            return Optional.empty();
        }
        if (named > 1) {
            throw new ToolFailure("A change of " + label(layer) + " names more than one of moveAbove, moveBelow and "
                    + "moveInto; name one place");
        }
        final String other = change.moveAbove().or(change::moveBelow).or(change::moveInto).orElseThrow();
        final Layer anchor = tree.require(other, change.moveInto().isPresent() ? new LayerKind[] {LayerKind.GROUP}
                : LayerKind.values());
        final List<String> inside = new ArrayList<>();
        collect(layer, inside);
        if (inside.contains(anchor.id())) {
            throw new ToolFailure("The layer " + label(layer) + " cannot move next to or into itself or a layer it "
                    + "holds");
        }
        final List<Layer> taken = without(layers, layer.id());
        final Place place;
        if (change.moveInto().isPresent()) {
            place = new Place(anchor.id(), anchor.layers().size());
        } else {
            final Place at = place(taken, null, anchor.id()).orElseThrow(() -> noLayer(anchor.id()));
            place = new Place(at.parent(), change.moveAbove().isPresent() ? at.index() + 1 : at.index());
        }
        if (place.parent() != null && tree.locked(place.parent())) {
            throw new ToolFailure("The group " + label(tree.require(place.parent(), LayerKind.GROUP)) + " is locked; "
                    + "a person unlocks it in the map before anyone may move layers into it");
        }
        return Optional.of(place);
    }

    /**
     * Adds the edits that replace the head's layer tree, and its next Tiled layer id where it grows.
     *
     * <p>The new tree passes {@link LayerLocks} as an agent's generic change of the head does. The next Tiled layer id
     * never falls below one past the highest id the head as read holds, so an id a removed layer had is never handed
     * out again, even under a counter an import left behind.
     *
     * @param edits       the call's edits
     * @param map         the map
     * @param head        the head as read
     * @param layers      the new layer tree
     * @param nextLayerId the next Tiled layer id after the change
     * @throws ToolFailure if the new tree changes what a lock protects
     */
    private static void propose(@NotNull final ToolEdits edits,
                                @NotNull final OpenMap map,
                                @NotNull final MapHead head,
                                @NotNull final List<Layer> layers,
                                final int nextLayerId) throws ToolFailure {
        final MapHead changed = withTree(head, layers, Math.max(nextTmxId(head), nextLayerId));
        final Optional<String> refused = LayerLocks.agentChange(head, changed);
        if (refused.isPresent()) {
            throw new ToolFailure(refused.get());
        }
        final JsonNode before = encode(head);
        final JsonNode after = encode(changed);
        edits.set(map.ref(), LAYERS, before.get("layers"), after.get("layers"));
        if (!Objects.equals(before.get("nextLayerId"), after.get("nextLayerId"))) {
            edits.set(map.ref(), NEXT_LAYER_ID, before.get("nextLayerId"), after.get("nextLayerId"));
        }
    }

    /**
     * Encodes a head as the map stores it.
     *
     * @param head the head
     * @return its JSON form
     */
    @NotNull
    private static JsonNode encode(@NotNull final MapHead head) {
        return MapModule.MAP_PARTS.headCodec().encodeStart(JsonNodeOps.INSTANCE, head)
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Returns the next Tiled layer id of a map, as the editor computes it: at least the head's counter and above every
     * id in use.
     *
     * @param head the head
     * @return the id
     */
    private static int nextTmxId(@NotNull final MapHead head) {
        int next = head.nextLayerId();
        for (final Layer layer : head.allLayers()) {
            next = Math.max(next, layer.tmxId() + 1);
        }
        return Math.max(1, next);
    }

    /**
     * Returns the name the editor gives a new layer, after how many layers of its kind the map has.
     *
     * @param kind the kind
     * @param tree the map's layers
     * @return the name
     */
    @NotNull
    private static String defaultName(@NotNull final NewLayerKind kind, @NotNull final LayerTree tree) {
        final LayerKind stored = LayerKind.valueOf(kind.name());
        final long count = tree.layers().stream().filter(layer -> layer.kind() == stored).count();
        return switch (kind) {
            case TILES -> "Tile Layer ";
            case OBJECTS -> "Object Layer ";
            case IMAGE -> "Image Layer ";
            case GROUP -> "Group ";
        } + (count + 1);
    }

    /**
     * Makes an empty layer as the editor does: a tile layer as large as the map, the others without size.
     *
     * @param head  the head
     * @param kind  the kind
     * @param id    the stable id
     * @param tmxId the Tiled id
     * @param name  the name
     * @return the layer
     */
    @NotNull
    private static Layer newLayer(@NotNull final MapHead head,
                                  @NotNull final LayerKind kind,
                                  @NotNull final String id,
                                  final int tmxId,
                                  @NotNull final String name) {
        final boolean tiles = kind == LayerKind.TILES;
        return new Layer(id, tmxId, kind, name, "", tiles ? head.width() : 0, tiles ? head.height() : 0, true, false,
                1.0, Optional.empty(), 0.0, 0.0, 1.0, 1.0, Optional.empty(), List.of(),
                tiles ? Optional.of(TileData.csv()) : Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), false, false, List.of(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Returns a copy of a head with another layer tree and next Tiled layer id.
     *
     * @param head        the head
     * @param layers      the layer tree
     * @param nextLayerId the next Tiled layer id
     * @return the copy
     */
    @NotNull
    private static MapHead withTree(@NotNull final MapHead head, @NotNull final List<Layer> layers,
                                    final int nextLayerId) {
        return new MapHead(head.version(), head.tiledVersion(), head.className(), head.orientation(),
                head.renderOrder(), head.compressionLevel(), head.width(), head.height(), head.tileWidth(),
                head.tileHeight(), head.hexSideLength(), head.staggerAxis(), head.staggerIndex(),
                head.parallaxOriginX(), head.parallaxOriginY(), head.backgroundColor(), head.infinite(), nextLayerId,
                head.nextObjectId(), head.properties(), head.editorSettings(), head.tilesets(), layers, head.variants(),
                head.form(), head.file());
    }

    /**
     * Finds where a layer lies in a tree.
     *
     * @param layers the list to search, and the lists inside its groups
     * @param parent the group that holds the list, or {@code null} for the map
     * @param id     the layer's id
     * @return its place, or empty if it is not there
     */
    @NotNull
    private static Optional<Place> place(@NotNull final List<Layer> layers,
                                         @Nullable final String parent,
                                         @NotNull final String id) {
        for (int index = 0; index < layers.size(); index++) {
            final Layer layer = layers.get(index);
            if (layer.id().equals(id)) {
                return Optional.of(new Place(parent, index));
            }
            final Optional<Place> inside = place(layer.layers(), layer.id(), id);
            if (inside.isPresent()) {
                return inside;
            }
        }
        return Optional.empty();
    }

    /**
     * Returns a tree with a layer inserted at a place.
     *
     * @param layers the tree
     * @param place  where the layer goes
     * @param layer  the layer
     * @return the new tree
     */
    @NotNull
    @Unmodifiable
    private static List<Layer> insert(@NotNull final List<Layer> layers,
                                      @NotNull final Place place,
                                      @NotNull final Layer layer) {
        if (place.parent() == null) {
            final List<Layer> copy = new ArrayList<>(layers);
            copy.add(Math.min(place.index(), copy.size()), layer);
            return List.copyOf(copy);
        }
        return replace(layers, place.parent(), group -> children(group, insert(group.layers(),
                new Place(null, place.index()), layer)));
    }

    /**
     * Returns a tree without a layer, a group with what it holds.
     *
     * @param layers the tree
     * @param id     the layer's id
     * @return the new tree
     */
    @NotNull
    @Unmodifiable
    private static List<Layer> without(@NotNull final List<Layer> layers, @NotNull final String id) {
        final List<Layer> kept = new ArrayList<>();
        for (final Layer layer : layers) {
            if (!layer.id().equals(id)) {
                kept.add(layer.layers().isEmpty() ? layer : children(layer, without(layer.layers(), id)));
            }
        }
        return List.copyOf(kept);
    }

    /**
     * Returns a tree with one layer replaced.
     *
     * @param layers the tree
     * @param id     the layer's id
     * @param change makes the new layer from the old
     * @return the new tree
     */
    @NotNull
    @Unmodifiable
    private static List<Layer> replace(@NotNull final List<Layer> layers,
                                       @NotNull final String id,
                                       @NotNull final UnaryOperator<Layer> change) {
        final List<Layer> next = new ArrayList<>();
        for (final Layer layer : layers) {
            if (layer.id().equals(id)) {
                next.add(change.apply(layer));
            } else {
                next.add(layer.layers().isEmpty() ? layer : children(layer, replace(layer.layers(), id, change)));
            }
        }
        return List.copyOf(next);
    }

    /**
     * Returns a copy of a group with other layers inside.
     *
     * @param group  the group
     * @param layers its new layers
     * @return the copy
     */
    @NotNull
    private static Layer children(@NotNull final Layer group, @NotNull final List<Layer> layers) {
        return new Layer(group.id(), group.tmxId(), group.kind(), group.name(), group.className(), group.width(),
                group.height(), group.visible(), group.locked(), group.opacity(), group.tintColor(), group.offsetX(),
                group.offsetY(), group.parallaxX(), group.parallaxY(), group.mode(), group.properties(), group.data(),
                group.color(), group.drawOrder(), group.image(), group.repeatX(), group.repeatY(), layers,
                group.spec(), group.variant(), group.form());
    }

    /**
     * Collects the ids of a layer and of every layer it holds.
     *
     * @param layer the layer
     * @param ids   receives the ids, the layer's first
     */
    private static void collect(@NotNull final Layer layer, @NotNull final List<String> ids) {
        ids.add(layer.id());
        for (final Layer inner : layer.layers()) {
            collect(inner, ids);
        }
    }

    /**
     * Names a layer in a sentence.
     *
     * @param layer the layer
     * @return its id with its name
     */
    @NotNull
    private static String label(@NotNull final Layer layer) {
        return layer.id() + " (\"" + layer.name() + "\")";
    }

    /**
     * Returns the failure for a layer the map does not have.
     *
     * @param id the id asked for
     * @return the failure
     */
    @NotNull
    private static ToolFailure noLayer(@NotNull final String id) {
        return new ToolFailure("The map has no layer " + id + "; map_read lists its layers");
    }

    /**
     * A place in a layer tree.
     *
     * @param parent the group whose list holds the place, or {@code null} for the map's own list
     * @param index  the index in that list; the last index is drawn on top
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Place(@Nullable String parent, int index) {
    }
}
