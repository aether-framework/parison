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

import de.splatgames.parison.map.agent.MapReader.OpenMap;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.agent.ObjectWriting.AddObjects;
import de.splatgames.parison.map.api.agent.ObjectWriting.ChangeObjects;
import de.splatgames.parison.map.api.agent.ObjectWriting.NewObject;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsAdded;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsChanged;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsRemoved;
import de.splatgames.parison.map.api.agent.ObjectWriting.RemoveObjects;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.OrderKeys;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.ObjectEdits;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The object tools of the Map module: add, change, move and remove objects of object layers.
 *
 * <p>A call is checked whole before it proposes anything: the layers exist, hold objects and are not locked, each
 * object is named once, values fit, and every object changed or removed still has the fingerprint the agent read.
 * Any failure changes nothing. A change proposes only the fields that differ, with what they held as its base, so
 * the live operation refuses it only when someone changed the same fields in the meantime; a pure move travels as a
 * move.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ObjectTools {

    /**
     * The JSON node factory.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The bit of a gid that rotates a hexagonal tile by 120 degrees.
     */
    private static final long HEXAGONAL_ROTATION = 0x1000_0000L;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ObjectTools() {
    }

    /**
     * Adds objects to one object layer, after its other objects.
     *
     * @param call the call
     * @return the new objects' ids
     * @throws ToolFailure if the call cannot be written as asked; nothing changes then
     */
    @NotNull
    public static ToolResult<ObjectsAdded> add(@NotNull final ToolCall<AddObjects> call) throws ToolFailure {
        final AddObjects input = call.input();
        if (input.objects().isEmpty()) {
            throw new ToolFailure("The call names no objects to add");
        }
        final MapReader reader = MapReader.of(call);
        final OpenMap map = reader.open(input.map());
        final Layer layer = new LayerTree(map.head()).requireWritable(input.layer(), LayerKind.OBJECTS);
        String last = "";
        for (final MapObject object : reader.objects(map, layer.id()).objects().values()) {
            if (object.order().compareTo(last) > 0) {
                last = object.order();
            }
        }
        final List<MapObject> created = new ArrayList<>();
        for (final NewObject wanted : input.objects()) {
            last = OrderKeys.between(last, "");
            created.add(create(map.head(), wanted, last));
        }
        final ToolEdits edits = call.edits();
        final ObjectEdits objects = edits.objects(map.ref(), MapApi.OBJECTS, layer.id());
        final List<ObjectsAdded.Added> added = new ArrayList<>();
        for (final MapObject object : created) {
            final String id = StableIds.next();
            objects.create(id, ObjectViews.json(object));
            added.add(new ObjectsAdded.Added(id, object.name()));
        }
        return ToolResult.of(new ObjectsAdded(added), edits);
    }

    /**
     * Changes and moves objects.
     *
     * @param call the call
     * @return how many objects change
     * @throws ToolFailure if the call cannot be written as asked; nothing changes then
     */
    @NotNull
    public static ToolResult<ObjectsChanged> change(@NotNull final ToolCall<ChangeObjects> call) throws ToolFailure {
        final ChangeObjects input = call.input();
        if (input.changes().isEmpty()) {
            throw new ToolFailure("The call names no objects to change");
        }
        final MapReader reader = MapReader.of(call);
        final OpenMap map = reader.open(input.map());
        final Found found = find(reader, map, input.changes().stream()
                .map(change -> new Named(change.layer(), change.id(), change.seen())).toList());
        final ToolEdits edits = call.edits();
        int changed = 0;
        for (final ChangeObjects.Change change : input.changes()) {
            final MapObject before = found.object(change.layer(), change.id());
            final MapObject after = changed(before, change);
            final ObjectNode old = ObjectViews.json(before);
            final ObjectNode now = ObjectViews.json(after);
            if (old.equals(now)) {
                continue;
            }
            final ObjectNode changes = NODES.objectNode();
            final ObjectNode base = NODES.objectNode();
            final Set<String> fields = new HashSet<>(old.propertyNames());
            fields.addAll(now.propertyNames());
            for (final String field : fields.stream().sorted().toList()) {
                final JsonNode was = old.get(field);
                final JsonNode is = now.get(field);
                if (was == null ? is != null : !was.equals(is)) {
                    changes.set(field, is == null ? NODES.nullNode() : is);
                    base.set(field, was == null ? NODES.nullNode() : was);
                }
            }
            final ObjectEdits objects = edits.objects(map.ref(), MapApi.OBJECTS, change.layer());
            if (changes.size() <= 2 && changes.propertyNames().stream().allMatch(field -> field.equals("x")
                    || field.equals("y"))) {
                // A move writes both coordinates, so its base names both, even when only one of them differs.
                base.set("x", old.get("x") == null ? NODES.nullNode() : old.get("x"));
                base.set("y", old.get("y") == null ? NODES.nullNode() : old.get("y"));
                objects.move(change.id(), after.x(), after.y(), base);
            } else {
                objects.update(change.id(), changes, base);
            }
            changed++;
        }
        return ToolResult.of(new ObjectsChanged(changed, input.changes().size() - changed), edits);
    }

    /**
     * Removes objects.
     *
     * @param call the call
     * @return how many objects are removed
     * @throws ToolFailure if the call cannot be written as asked; nothing changes then
     */
    @NotNull
    public static ToolResult<ObjectsRemoved> remove(@NotNull final ToolCall<RemoveObjects> call) throws ToolFailure {
        final RemoveObjects input = call.input();
        if (input.objects().isEmpty()) {
            throw new ToolFailure("The call names no objects to remove");
        }
        final MapReader reader = MapReader.of(call);
        final OpenMap map = reader.open(input.map());
        final Found found = find(reader, map, input.objects().stream()
                .map(removal -> new Named(removal.layer(), removal.id(), removal.seen())).toList());
        final ToolEdits edits = call.edits();
        for (final RemoveObjects.Removal removal : input.objects()) {
            edits.objects(map.ref(), MapApi.OBJECTS, removal.layer()).delete(removal.id(),
                    ObjectViews.json(found.object(removal.layer(), removal.id())));
        }
        return ToolResult.of(new ObjectsRemoved(input.objects().size()), edits);
    }

    /**
     * Finds the objects a call names and checks that none changed since the agent read it.
     *
     * @param reader the reader
     * @param map    the map
     * @param named  the objects with their fingerprints
     * @return the objects found
     * @throws ToolFailure if a layer cannot be changed, an object is named twice or missing, or one changed
     */
    @NotNull
    private static Found find(@NotNull final MapReader reader,
                              @NotNull final OpenMap map,
                              @NotNull final List<Named> named) throws ToolFailure {
        final LayerTree tree = new LayerTree(map.head());
        final Map<String, ObjectSet<MapObject>> layers = new HashMap<>();
        final Set<String> ids = new HashSet<>();
        final List<String> stale = new ArrayList<>();
        for (final Named object : named) {
            if (!ids.add(object.id())) {
                throw new ToolFailure("The object " + object.id() + " is named twice; name each object once");
            }
            if (!layers.containsKey(object.layer())) {
                tree.requireWritable(object.layer(), LayerKind.OBJECTS);
                layers.put(object.layer(), reader.objects(map, object.layer()));
            }
            final Optional<MapObject> found = layers.get(object.layer()).find(object.id());
            if (found.isEmpty()) {
                throw new ToolFailure("The layer " + object.layer() + " has no object " + object.id()
                        + "; objects_read lists its objects");
            }
            if (!ObjectViews.fingerprint(found.get()).equals(object.seen())) {
                stale.add(object.id());
            }
        }
        if (!stale.isEmpty()) {
            throw new ToolFailure("Objects changed since they were read, so nothing was written: "
                    + String.join(", ", stale) + ". Read them again with objects_read and decide anew");
        }
        return new Found(layers);
    }

    /**
     * Builds an object to add.
     *
     * @param head   the map's head
     * @param wanted what the agent asked for
     * @param order  the object's order key
     * @return the object, numbered by Parison when it is stored
     * @throws ToolFailure if a value does not fit
     */
    @NotNull
    private static MapObject create(@NotNull final MapHead head,
                                    @NotNull final NewObject wanted,
                                    @NotNull final String order) throws ToolFailure {
        final ObjectShape shape = switch (wanted.shape()) {
            case RECTANGLE -> ObjectShape.RECTANGLE;
            case ELLIPSE -> ObjectShape.ELLIPSE;
            case POINT -> ObjectShape.POINT;
        };
        if (shape == ObjectShape.POINT && (wanted.width().isPresent() || wanted.height().isPresent())) {
            throw new ToolFailure("A point has no size; leave out width and height of " + label(wanted.name()));
        }
        final long gid = wanted.gid().orElse(0L);
        if (gid != 0) {
            if (shape != ObjectShape.RECTANGLE) {
                throw new ToolFailure("A tile object is a RECTANGLE; " + label(wanted.name()) + " is shaped "
                        + wanted.shape());
            }
            checkTile(head, gid);
        }
        final double width = size(wanted.width().orElse(0.0), "width", wanted.name());
        final double height = size(wanted.height().orElse(0.0), "height", wanted.name());
        try {
            return new MapObject(wanted.x(), wanted.y(), 0, order, wanted.name(), wanted.type().orElse(""), shape,
                    width, height, wanted.rotation().orElse(0.0), gid, true, 1.0, Optional.empty(), List.of(),
                    Optional.empty(), ObjectViews.set(List.of(), wanted.properties()), Optional.empty());
        } catch (final IllegalArgumentException invalid) {
            throw new ToolFailure("The object " + label(wanted.name()) + " cannot be added: "
                    + invalid.getMessage());
        }
    }

    /**
     * Applies a change to an object.
     *
     * @param before the object as it is
     * @param change the change
     * @return the object after the change
     * @throws ToolFailure if a value does not fit
     */
    @NotNull
    private static MapObject changed(@NotNull final MapObject before,
                                     @NotNull final ChangeObjects.Change change) throws ToolFailure {
        final String name = change.name().orElse(before.name());
        final double width = size(change.width().orElse(before.width()), "width", name);
        final double height = size(change.height().orElse(before.height()), "height", name);
        if (before.shape() == ObjectShape.POINT && (width != 0 || height != 0)) {
            throw new ToolFailure("A point has no size; leave out width and height of " + label(name));
        }
        try {
            return new MapObject(change.x().orElse(before.x()), change.y().orElse(before.y()), before.tmxId(),
                    before.order(), name, change.type().orElse(before.type()), before.shape(), width, height,
                    change.rotation().orElse(before.rotation()), before.gid(),
                    change.visible().orElse(before.visible()), before.opacity(), before.template(), before.points(),
                    before.text(), ObjectViews.set(before.properties(), change.properties()), before.form(),
                    before.payloads());
        } catch (final IllegalArgumentException invalid) {
            throw new ToolFailure("The object " + change.id() + " cannot be changed so: " + invalid.getMessage());
        }
    }

    /**
     * Checks a size.
     *
     * @param value the size in pixels
     * @param what  which size
     * @param name  the object's name
     * @return the size
     * @throws ToolFailure if the size is negative
     */
    private static double size(final double value, @NotNull final String what, @NotNull final String name)
            throws ToolFailure {
        if (!(value >= 0)) {
            throw new ToolFailure("The " + what + " of " + label(name) + " is " + value + "; a size is at least 0");
        }
        return value;
    }

    /**
     * Checks that a gid shows a tile of the map.
     *
     * @param head the map's head
     * @param gid  the gid with its flip bits
     * @throws ToolFailure if it shows none
     */
    private static void checkTile(@NotNull final MapHead head, final long gid) throws ToolFailure {
        final boolean hexagonal = "hexagonal".equals(head.orientation());
        final long tile = gid & TilesetUse.MAX_GID;
        if ((!hexagonal && (gid & HEXAGONAL_ROTATION) != 0) || tile == 0 || head.tilesetOf(tile) < 0) {
            throw new ToolFailure("The gid " + gid + " shows no tile of the map's tilesets; map_read lists the "
                    + "gids each tileset covers");
        }
    }

    /**
     * Names an object for a message.
     *
     * @param name the object's name
     * @return the name in quotes, or "an unnamed object"
     */
    @NotNull
    private static String label(@NotNull final String name) {
        return name.isEmpty() ? "an unnamed object" : "\"" + name + "\"";
    }

    /**
     * An object a call names, with the fingerprint the agent read.
     *
     * @param layer the layer's id
     * @param id    the object's id
     * @param seen  the fingerprint
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Named(@NotNull String layer, @NotNull String id, @NotNull String seen) {
    }

    /**
     * The objects of the layers a call names.
     *
     * @param layers the objects by layer id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Found(@NotNull Map<String, ObjectSet<MapObject>> layers) {

        /**
         * Returns an object the call named, which was checked to exist.
         *
         * @param layer the layer's id
         * @param id    the object's id
         * @return the object
         */
        @NotNull
        MapObject object(@NotNull final String layer, @NotNull final String id) {
            return this.layers.get(layer).find(id).orElseThrow();
        }
    }
}
