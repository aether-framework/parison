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

package de.splatgames.parison.server.content.document.service;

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
import tools.jackson.databind.JsonNode;

/**
 * Tells whether two contents differ only in their leaves: whether every difference between them is one that the list
 * of changed leaves names.
 *
 * <p>The changed leaves of a content are compared as the history compares them: objects property by property, an
 * array whose elements are all objects with distinct string ids element by element by id, every other value as one
 * leaf. Two differences escape that list: elements with ids that keep their ids but change their order, and empty
 * objects and arrays, which have no leaves. A writer who may only change certain leaves must not make either, since
 * no leaf governs them; this class finds both.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContentShape {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ContentShape() {
    }

    /**
     * Tells whether every difference between two contents lies in their leaves.
     *
     * @param before the earlier content
     * @param after  the later content
     * @return {@code true} if no element with an id moved relative to the others both contents hold, and no empty
     *         object or array was added, removed or put in place of another value
     */
    static boolean kept(@NotNull final JsonNode before, @NotNull final JsonNode after) {
        return walk(before, after);
    }

    /**
     * Compares two values at one place.
     *
     * @param before the earlier value, or {@code null} if absent
     * @param after  the later value, or {@code null} if absent
     * @return {@code true} if they differ only in leaves
     */
    private static boolean walk(@Nullable final JsonNode before, @Nullable final JsonNode after) {
        if (Objects.equals(before, after)) {
            return true;
        }
        if (before == null || after == null) {
            return noEmpty(before == null ? after : before);
        }
        if (before.isObject() && after.isObject()) {
            final Set<String> names = new LinkedHashSet<>(names(before));
            names.addAll(names(after));
            for (final String name : names) {
                if (!walk(before.get(name), after.get(name))) {
                    return false;
                }
            }
            return true;
        }
        if (identified(before) && identified(after)) {
            final Map<String, JsonNode> earlier = elements(before);
            final Map<String, JsonNode> later = elements(after);
            final List<String> kept = new ArrayList<>(earlier.keySet());
            kept.retainAll(later.keySet());
            final List<String> now = new ArrayList<>(later.keySet());
            now.retainAll(earlier.keySet());
            if (!kept.equals(now)) {
                return false;
            }
            final Set<String> ids = new LinkedHashSet<>(earlier.keySet());
            ids.addAll(later.keySet());
            for (final String id : ids) {
                if (!walk(earlier.get(id), later.get(id))) {
                    return false;
                }
            }
            return true;
        }
        return (container(before) == null && container(after) == null) || (noEmpty(before) && noEmpty(after));
    }

    /**
     * Tells whether a value holds no empty object or array that would be walked as a container.
     *
     * @param value the value, or {@code null}
     * @return {@code true} if it has none
     */
    private static boolean noEmpty(@Nullable final JsonNode value) {
        final List<JsonNode> children = container(value);
        if (children == null) {
            return true;
        }
        if (children.isEmpty()) {
            return false;
        }
        for (final JsonNode child : children) {
            if (!noEmpty(child)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the children of a value that is walked as a container.
     *
     * @param value the value, or {@code null}
     * @return the property values of an object or the elements of an array with ids; {@code null} for a leaf or an
     *         absent value
     */
    @Nullable
    private static List<JsonNode> container(@Nullable final JsonNode value) {
        if (value == null || (!value.isObject() && !identified(value))) {
            return null;
        }
        final List<JsonNode> children = new ArrayList<>(value.size());
        if (value.isObject()) {
            for (final Map.Entry<String, JsonNode> property : value.properties()) {
                children.add(property.getValue());
            }
        } else {
            for (int index = 0; index < value.size(); index++) {
                children.add(value.get(index));
            }
        }
        return children;
    }

    /**
     * Returns the property names of an object, in its order.
     *
     * @param value the object
     * @return the names
     */
    @NotNull
    private static List<String> names(@NotNull final JsonNode value) {
        final List<String> names = new ArrayList<>(value.size());
        for (final Map.Entry<String, JsonNode> property : value.properties()) {
            names.add(property.getKey());
        }
        return names;
    }

    /**
     * Returns the elements of an array with ids by id, in its order.
     *
     * @param value an array with ids
     * @return the elements by id
     */
    @NotNull
    private static Map<String, JsonNode> elements(@NotNull final JsonNode value) {
        final Map<String, JsonNode> elements = new LinkedHashMap<>();
        for (int index = 0; index < value.size(); index++) {
            final JsonNode element = value.get(index);
            elements.put(element.get("id").stringValue(), element);
        }
        return elements;
    }

    /**
     * Tells whether a value is an array whose elements are all objects with a string {@code id}, no id repeated.
     *
     * @param value the value
     * @return {@code true} for such an array, also for an empty one
     */
    private static boolean identified(@NotNull final JsonNode value) {
        if (!value.isArray()) {
            return false;
        }
        final Set<String> ids = new HashSet<>();
        for (int index = 0; index < value.size(); index++) {
            final JsonNode element = value.get(index);
            final JsonNode id = element.isObject() ? element.get("id") : null;
            if (id == null || !id.isString() || !ids.add(id.stringValue())) {
                return false;
            }
        }
        return true;
    }
}
