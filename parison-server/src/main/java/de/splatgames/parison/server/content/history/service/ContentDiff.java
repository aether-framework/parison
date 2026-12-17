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

package de.splatgames.parison.server.content.history.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Lists the leaf properties in which two document contents differ, each with its value before and after.
 *
 * <h2>Leaves</h2>
 * Objects are compared property by property. An array whose elements are all objects with a string {@code id}, no
 * id repeated, is compared element by element by id, so an entry keeps its path when entries before it are added,
 * removed or moved. An empty array counts as such an array without elements. Everything else is a leaf and is
 * compared as one value: strings, numbers, booleans, {@code null}, and every other array. Empty objects and empty
 * arrays have no leaves, so adding or removing one alone is no change. The order of elements with ids is not
 * compared: moving an entry changes no property.
 *
 * <p>Where one side has a leaf and the other side a container, or an array with ids meets another array, both sides
 * are reduced to their leaves and compared path by path: the old leaves are removed, the new ones added.
 *
 * <p>The changes come in the order of a walk that visits the earlier content's properties and elements in their order
 * first, then those only the later content has. Paths are written by {@link ContentPaths}; a subtree that equals its
 * counterpart is compared once and not walked further.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContentPaths
 */
public final class ContentDiff {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ContentDiff() {
    }

    /**
     * Lists the leaves that differ between two contents.
     *
     * @param before the earlier content, or {@code null} if there was none
     * @param after  the later content, or {@code null} if there is none
     * @return the changed leaves in walk order; empty if both are equal
     */
    @NotNull
    @Unmodifiable
    public static List<Change> between(@Nullable final JsonNode before, @Nullable final JsonNode after) {
        final List<Change> changes = new ArrayList<>();
        walk(ContentPaths.ROOT, before, after, changes);
        return List.copyOf(changes);
    }

    /**
     * Compares two values at one path and adds every leaf that differs.
     *
     * @param path    the path of both values
     * @param before  the earlier value, or {@code null} if absent
     * @param after   the later value, or {@code null} if absent
     * @param changes the list to add to
     */
    private static void walk(@NotNull final String path,
                             @Nullable final JsonNode before,
                             @Nullable final JsonNode after,
                             @NotNull final List<Change> changes) {
        if (Objects.equals(before, after)) {
            return;
        }
        final Shape beforeShape = shape(before);
        final Shape afterShape = shape(after);
        if (both(beforeShape, afterShape, Shape.OBJECT)) {
            final Set<String> names = new LinkedHashSet<>();
            names.addAll(names(before));
            names.addAll(names(after));
            for (final String name : names) {
                walk(ContentPaths.property(path, name), before == null ? null : before.get(name),
                        after == null ? null : after.get(name), changes);
            }
            return;
        }
        if (both(beforeShape, afterShape, Shape.IDENTIFIED)) {
            final Map<String, JsonNode> earlier = elements(before);
            final Map<String, JsonNode> later = elements(after);
            final Set<String> ids = new LinkedHashSet<>(earlier.keySet());
            ids.addAll(later.keySet());
            for (final String id : ids) {
                walk(ContentPaths.element(path, id), earlier.get(id), later.get(id), changes);
            }
            return;
        }
        final Map<String, JsonNode> earlier = new LinkedHashMap<>();
        flatten(path, before, earlier);
        final Map<String, JsonNode> later = new LinkedHashMap<>();
        flatten(path, after, later);
        final Set<String> paths = new LinkedHashSet<>(earlier.keySet());
        paths.addAll(later.keySet());
        for (final String leaf : paths) {
            final JsonNode old = earlier.get(leaf);
            final JsonNode current = later.get(leaf);
            if (!Objects.equals(old, current)) {
                changes.add(new Change(leaf, old, current));
            }
        }
    }

    /**
     * Tells whether two shapes can be walked together as containers of one kind: each is that kind or absent.
     *
     * @param before the earlier shape
     * @param after  the later shape
     * @param kind   the container kind
     * @return {@code true} if both are {@code kind} or {@link Shape#ABSENT}
     */
    private static boolean both(@NotNull final Shape before, @NotNull final Shape after, @NotNull final Shape kind) {
        return (before == kind || before == Shape.ABSENT) && (after == kind || after == Shape.ABSENT);
    }

    /**
     * Adds every leaf of a value under a path.
     *
     * @param path   the path of the value
     * @param value  the value, or {@code null} if absent
     * @param leaves the map to add to, path to leaf value
     */
    private static void flatten(@NotNull final String path,
                                @Nullable final JsonNode value,
                                @NotNull final Map<String, JsonNode> leaves) {
        switch (shape(value)) {
            case ABSENT -> {
                // An absent value has no leaves.
            }
            case OBJECT -> {
                for (final String name : names(value)) {
                    flatten(ContentPaths.property(path, name), Objects.requireNonNull(value).get(name), leaves);
                }
            }
            case IDENTIFIED -> {
                for (final Map.Entry<String, JsonNode> element : elements(value).entrySet()) {
                    flatten(ContentPaths.element(path, element.getKey()), element.getValue(), leaves);
                }
            }
            case LEAF -> leaves.put(path, Objects.requireNonNull(value));
        }
    }

    /**
     * Returns the property names of an object, in its order.
     *
     * @param value the object, or {@code null}
     * @return the names; empty for {@code null}
     */
    @NotNull
    private static List<String> names(@Nullable final JsonNode value) {
        if (value == null) {
            return List.of();
        }
        final List<String> names = new ArrayList<>(value.size());
        for (final Map.Entry<String, JsonNode> property : value.properties()) {
            names.add(property.getKey());
        }
        return names;
    }

    /**
     * Returns the elements of an array with ids by id, in its order.
     *
     * @param value an array of shape {@link Shape#IDENTIFIED}, or {@code null}
     * @return the elements by id; empty for {@code null}
     */
    @NotNull
    private static Map<String, JsonNode> elements(@Nullable final JsonNode value) {
        final Map<String, JsonNode> elements = new LinkedHashMap<>();
        if (value != null) {
            for (int index = 0; index < value.size(); index++) {
                final JsonNode element = value.get(index);
                elements.put(element.get("id").stringValue(), element);
            }
        }
        return elements;
    }

    /**
     * Classifies a value for the walk.
     *
     * @param value the value, or {@code null} if absent
     * @return the shape
     */
    @NotNull
    private static Shape shape(@Nullable final JsonNode value) {
        if (value == null) {
            return Shape.ABSENT;
        }
        if (value.isObject()) {
            return Shape.OBJECT;
        }
        if (value.isArray() && identified(value)) {
            return Shape.IDENTIFIED;
        }
        return Shape.LEAF;
    }

    /**
     * Tells whether every element of an array is an object with a string {@code id} and no id repeats.
     *
     * @param array the array
     * @return {@code true} for such an array, also for an empty one
     */
    private static boolean identified(@NotNull final JsonNode array) {
        final Set<String> ids = new HashSet<>();
        for (int index = 0; index < array.size(); index++) {
            final JsonNode element = array.get(index);
            final JsonNode id = element.isObject() ? element.get("id") : null;
            if (id == null || !id.isString() || !ids.add(id.stringValue())) {
                return false;
            }
        }
        return true;
    }

    /**
     * How a value takes part in the walk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Shape {

        /**
         * No value: the property or element does not exist.
         */
        ABSENT,

        /**
         * An object, walked property by property.
         */
        OBJECT,

        /**
         * An array whose elements all have a unique string id, walked element by element; also an empty array.
         */
        IDENTIFIED,

        /**
         * Any other value, compared as a whole.
         */
        LEAF
    }

    /**
     * One leaf that differs.
     *
     * @param path   the leaf's path, see {@link ContentPaths}
     * @param before the earlier value, or {@code null} if the leaf did not exist
     * @param after  the later value, or {@code null} if the leaf was removed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Change(@NotNull String path, @Nullable JsonNode before, @Nullable JsonNode after) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code path} is {@code null}
         * @throws IllegalArgumentException if both values are {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Change {
            Objects.requireNonNull(path, "path");
            if (before == null && after == null) {
                throw new IllegalArgumentException("A change of " + path + " needs a value before or after it");
            }
        }
    }
}
