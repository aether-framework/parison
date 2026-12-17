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

package de.splatgames.parison.map.tiled;

import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Turns the Tiled ids of {@code object} properties into the stable ids of their targets when a map is read, and the
 * stable ids back into the targets' current Tiled ids when it is written.
 *
 * <p>Tiled points from a property at an object by the object's Tiled id, which changes when objects are renumbered,
 * copied between maps or created by two people at once. A map read from a file therefore resolves every
 * {@code object} property, at any depth of class members and list items, of the map, its layers and its objects,
 * once every layer is read, since a property may point at an object of a later layer. A Tiled id that names no
 * object of the map, and {@code 0} for none, keeps its text alone. Writing looks the stable id up among the map's
 * objects and writes the target's Tiled id; a target that is gone, or a property that never resolved, writes its text.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ObjectRefs {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ObjectRefs() {
    }

    /**
     * Indexes the objects of a map by their Tiled ids; an id two objects share names the first one by layer order of
     * the sorted layer ids and object ids, so the choice does not depend on hashing.
     *
     * @param objects the object sets by layer id
     * @return the stable ids by Tiled id; objects without one are left out
     */
    @NotNull
    public static Map<Integer, String> byTmxId(@NotNull final SortedMap<String, ObjectSet<MapObject>> objects) {
        final Map<Integer, String> index = new HashMap<>();
        for (final ObjectSet<MapObject> set : objects.values()) {
            for (final Map.Entry<String, MapObject> entry : set.objects().entrySet()) {
                final int tmxId = entry.getValue().tmxId();
                if (tmxId > 0) {
                    index.putIfAbsent(tmxId, entry.getKey());
                }
            }
        }
        return index;
    }

    /**
     * Indexes the objects of a map by their stable ids, for writing.
     *
     * @param objects the object sets by layer id
     * @return the Tiled ids by stable id; objects without one are left out
     */
    @NotNull
    public static Map<String, Integer> tmxIds(@NotNull final SortedMap<String, ObjectSet<MapObject>> objects) {
        final Map<String, Integer> index = new HashMap<>();
        for (final ObjectSet<MapObject> set : objects.values()) {
            for (final Map.Entry<String, MapObject> entry : set.objects().entrySet()) {
                if (entry.getValue().tmxId() > 0) {
                    index.put(entry.getKey(), entry.getValue().tmxId());
                }
            }
        }
        return index;
    }

    /**
     * Resolves the references of the map objects' properties in place.
     *
     * @param objects the object sets by layer id, changed in place
     * @param index   the stable ids by Tiled id
     */
    public static void resolveObjects(@NotNull final SortedMap<String, ObjectSet<MapObject>> objects,
                               @NotNull final Map<Integer, String> index) {
        for (final ObjectSet<MapObject> set : objects.values()) {
            for (final Map.Entry<String, MapObject> entry : List.copyOf(set.objects().entrySet())) {
                final MapObject object = entry.getValue();
                final List<Property> resolved = resolve(object.properties(), index);
                if (!resolved.equals(object.properties())) {
                    set.put(entry.getKey(), new MapObject(object.x(), object.y(), object.tmxId(), object.order(),
                            object.name(), object.type(), object.shape(), object.width(), object.height(),
                            object.rotation(), object.gid(), object.visible(), object.opacity(), object.template(),
                            object.points(), object.text(), resolved, object.form(), object.payloads()));
                }
            }
        }
    }

    /**
     * Resolves the {@code object} properties of layers and of the layers of their groups.
     *
     * @param layers the layers
     * @param index  the stable ids by Tiled id
     * @return the layers, equal to the given ones when nothing changed
     */
    @NotNull
    @Unmodifiable
    public static List<Layer> resolveLayers(@NotNull final List<Layer> layers,
                                            @NotNull final Map<Integer, String> index) {
        final List<Layer> out = new ArrayList<>(layers.size());
        boolean changed = false;
        for (final Layer layer : layers) {
            final List<Property> properties = resolve(layer.properties(), index);
            final List<Layer> children = resolveLayers(layer.layers(), index);
            if (properties.equals(layer.properties()) && children.equals(layer.layers())) {
                out.add(layer);
                continue;
            }
            changed = true;
            out.add(new Layer(layer.id(), layer.tmxId(), layer.kind(), layer.name(), layer.className(), layer.width(),
                    layer.height(), layer.visible(), layer.locked(), layer.opacity(), layer.tintColor(),
                    layer.offsetX(), layer.offsetY(), layer.parallaxX(), layer.parallaxY(), layer.mode(), properties,
                    layer.data(), layer.color(), layer.drawOrder(), layer.image(), layer.repeatX(), layer.repeatY(),
                    children, layer.spec(), layer.variant(), layer.form()));
        }
        return changed ? List.copyOf(out) : layers;
    }

    /**
     * Resolves {@code object} properties, members and items included.
     *
     * @param properties the properties
     * @param index      the stable ids by Tiled id
     * @return the properties, equal to the given ones when nothing changed
     */
    @NotNull
    @Unmodifiable
    public static List<Property> resolve(@NotNull final List<Property> properties,
                                         @NotNull final Map<Integer, String> index) {
        final List<Property> out = new ArrayList<>(properties.size());
        boolean changed = false;
        for (final Property property : properties) {
            Property next = property;
            if (Property.OBJECT.equals(property.type()) && property.object().isEmpty()) {
                final Optional<String> target = property.asLong().stream()
                        .filter(id -> id > 0 && id <= Integer.MAX_VALUE)
                        .mapToObj(id -> index.get((int) id)).filter(found -> found != null).findFirst();
                if (target.isPresent()) {
                    next = property.withObject(target);
                }
            }
            final List<Property> members = resolve(next.members(), index);
            final List<Property> items = resolve(next.items(), index);
            if (!members.equals(next.members()) || !items.equals(next.items())) {
                next = next.withNested(members, items);
            }
            changed |= !next.equals(property);
            out.add(next);
        }
        return changed ? List.copyOf(out) : properties;
    }

    /**
     * Returns the text a property's value is written with: for an {@code object} property whose target the map still
     * holds, the target's current Tiled id; otherwise the value as it is.
     *
     * @param property the property
     * @param tmxIds   the Tiled ids by stable id
     * @return the value to write
     */
    @NotNull
    public static String written(@NotNull final Property property, @NotNull final Map<String, Integer> tmxIds) {
        if (!Property.OBJECT.equals(property.type()) || property.object().isEmpty()) {
            return property.value();
        }
        final Integer tmxId = tmxIds.get(property.object().get());
        if (tmxId == null) {
            return property.value();
        }
        // The text as read stays where it still names the same object, so 07 is not rewritten as 7.
        return property.asLong().isPresent() && property.asLong().getAsLong() == tmxId
                ? property.value() : Integer.toString(tmxId);
    }
}
