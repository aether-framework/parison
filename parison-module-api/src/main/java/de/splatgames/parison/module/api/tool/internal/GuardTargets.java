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

package de.splatgames.parison.module.api.tool.internal;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * What Parison's write guard asks a module's scope resolver about, computed the same way on the server and in the
 * module test kit, so a test of a narrowed caller refuses exactly what the server refuses.
 *
 * <h2>Leaves</h2>
 * {@link #leaves} lists the places in which two values of a document differ, as the content history records them:
 * objects are entered property by property, arrays whose elements are all objects with a unique string {@code id}
 * element by element, and every other value is one leaf. A place whose shape changes (an object that becomes a text,
 * say) lists every leaf of both shapes that differs. Empty objects and empty identified arrays have no leaves.
 *
 * <h2>Parts</h2>
 * {@link #part} names a changed part of a document stored in parts as the resolver reads it: by its kind, its layer
 * (the key's second segment, or nothing) and the object changed in it; a change of the whole part names the rest of
 * the key as the object, so a resolver that decides by kind and layer decides it as well.
 *
 * <p>This class has only static methods and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class GuardTargets {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private GuardTargets() {
    }

    /**
     * Lists the leaves in which two values differ.
     *
     * @param at     the place of both values in the document, such as {@link DocumentPath#ROOT} or {@code /head}
     * @param before the earlier value, or {@code null} for none
     * @param after  the later value, or {@code null} for none
     * @return the paths of the differing leaves, in the order the content history lists them
     * @throws NullPointerException if {@code at} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<DocumentPath> leaves(@NotNull final DocumentPath at,
                                            @Nullable final JsonNode before,
                                            @Nullable final JsonNode after) {
        Objects.requireNonNull(at, "at");
        final List<DocumentPath> changes = new ArrayList<>();
        walk(at, before, after, changes);
        return List.copyOf(changes);
    }

    /**
     * Names a changed part as a module's scope resolver reads it.
     *
     * @param key      the part's key, such as {@code objects/npcs/0_0}
     * @param objectId the object changed in it, or {@code null} for a change of the whole part
     * @return the target
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public static ScopeTarget part(@NotNull final String key, @Nullable final String objectId) {
        Objects.requireNonNull(key, "key");
        final String[] segments = key.split("/", 3);
        final String layer = segments.length > 1 ? segments[1] : "";
        final String object = objectId != null ? objectId : segments.length > 2 ? segments[2] : key;
        return new ScopeTarget.ObjectFields(segments[0], layer, object, Set.of());
    }

    /**
     * Collects the differing leaves of two values at one place.
     *
     * @param path    the place
     * @param before  the earlier value
     * @param after   the later value
     * @param changes receives the paths
     */
    private static void walk(@NotNull final DocumentPath path,
                             @Nullable final JsonNode before,
                             @Nullable final JsonNode after,
                             @NotNull final List<DocumentPath> changes) {
        if (Objects.equals(before, after)) {
            return;
        }
        final Shape was = shape(before);
        final Shape is = shape(after);
        if (both(was, is, Shape.OBJECT)) {
            final Set<String> names = new LinkedHashSet<>(names(before));
            names.addAll(names(after));
            for (final String name : names) {
                walk(path.property(name), before == null ? null : before.get(name),
                        after == null ? null : after.get(name), changes);
            }
            return;
        }
        if (both(was, is, Shape.IDENTIFIED)) {
            final Map<String, JsonNode> earlier = elements(before);
            final Map<String, JsonNode> later = elements(after);
            final Set<String> ids = new LinkedHashSet<>(earlier.keySet());
            ids.addAll(later.keySet());
            for (final String id : ids) {
                walk(path.element(id), earlier.get(id), later.get(id), changes);
            }
            return;
        }
        final Map<DocumentPath, JsonNode> earlier = new LinkedHashMap<>();
        flatten(path, before, earlier);
        final Map<DocumentPath, JsonNode> later = new LinkedHashMap<>();
        flatten(path, after, later);
        final Set<DocumentPath> paths = new LinkedHashSet<>(earlier.keySet());
        paths.addAll(later.keySet());
        for (final DocumentPath leaf : paths) {
            if (!Objects.equals(earlier.get(leaf), later.get(leaf))) {
                changes.add(leaf);
            }
        }
    }

    /**
     * Tells whether two shapes are both of a kind, an absent value counting as any.
     *
     * @param before the earlier shape
     * @param after  the later shape
     * @param kind   the kind
     * @return {@code true} if each is the kind or absent
     */
    private static boolean both(@NotNull final Shape before, @NotNull final Shape after, @NotNull final Shape kind) {
        return (before == kind || before == Shape.ABSENT) && (after == kind || after == Shape.ABSENT);
    }

    /**
     * Collects every leaf of a value.
     *
     * @param path   the value's place
     * @param value  the value, or {@code null}
     * @param leaves receives each leaf by path
     */
    private static void flatten(@NotNull final DocumentPath path,
                                @Nullable final JsonNode value,
                                @NotNull final Map<DocumentPath, JsonNode> leaves) {
        switch (shape(value)) {
            case ABSENT -> {
                // An absent value has no leaves.
            }
            case OBJECT -> {
                for (final String name : names(value)) {
                    flatten(path.property(name), Objects.requireNonNull(value).get(name), leaves);
                }
            }
            case IDENTIFIED -> {
                for (final Map.Entry<String, JsonNode> element : elements(value).entrySet()) {
                    flatten(path.element(element.getKey()), element.getValue(), leaves);
                }
            }
            case LEAF -> leaves.put(path, Objects.requireNonNull(value));
        }
    }

    /**
     * Lists the property names of an object in order.
     *
     * @param value the object, or {@code null}
     * @return the names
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
     * Returns the elements of an identified array by id, in order.
     *
     * @param value the array, or {@code null}
     * @return the elements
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
     * Tells a value's shape.
     *
     * @param value the value, or {@code null}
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
     * Tells whether every element of an array is an object with a unique string {@code id}; an empty array is.
     *
     * @param array the array
     * @return {@code true} if the array is entered element by element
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
     * The shape of a value, as the walk enters it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Shape {

        /**
         * No value.
         */
        ABSENT,

        /**
         * A JSON object.
         */
        OBJECT,

        /**
         * An array whose elements are all objects with a unique string {@code id}.
         */
        IDENTIFIED,

        /**
         * Any other value.
         */
        LEAF
    }
}
