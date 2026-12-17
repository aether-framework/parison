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

package de.splatgames.parison.server.content.document.patch;

import de.splatgames.parison.module.api.document.DocumentPath;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads, compares and writes single values of document content by their {@link DocumentPath}.
 *
 * <h2>Rules</h2>
 * The rules are those the module test kit applies to a tool's path edits, so a patch the host stores and the result a
 * module author sees in a test agree:
 * <ul>
 *   <li>A property segment enters an object, an element segment the element with that {@code id} of an array whose
 *       elements are all objects with unique string ids. Any other array is one value and is never entered.</li>
 *   <li>A JSON {@code null} is a value like any other; only an absent value is "nothing".</li>
 *   <li>Numbers are compared by value, so {@code 1} and {@code 1.0} are the same value; objects by their properties,
 *       arrays element by element.</li>
 *   <li>A new element is appended to its array and must be an object whose {@code id} is the segment's id; the
 *       {@code id} of an element is its identity and is never set or removed on its own.</li>
 * </ul>
 *
 * <p>The class is stateless and thread-safe; the trees it writes into are not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JsonPaths {

    /**
     * Creates the nodes of new containers.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private JsonPaths() {
    }

    /**
     * Returns the value at a path.
     *
     * @param root the content
     * @param path the path
     * @return the value, or {@code null} if nothing is there
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static JsonNode valueAt(@NotNull final JsonNode root, @NotNull final DocumentPath path) {
        Objects.requireNonNull(root, "root");
        JsonNode current = root;
        for (final DocumentPath.Segment segment : Objects.requireNonNull(path, "path").segments()) {
            current = child(current, segment);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    /**
     * Tells whether two values at a path are the same: both absent, or equal by the rules of the class comment.
     *
     * @param left  one value, or {@code null} for absent
     * @param right the other, or {@code null} for absent
     * @return {@code true} if they are the same
     */
    @Contract(pure = true)
    public static boolean same(@Nullable final JsonNode left, @Nullable final JsonNode right) {
        if (left == null || right == null) {
            return left == null && right == null;
        }
        if (left.isNumber() && right.isNumber()) {
            final BigDecimal a = decimal(left);
            final BigDecimal b = decimal(right);
            return (a != null && b != null) ? a.compareTo(b) == 0 : left.doubleValue() == right.doubleValue();
        }
        if (left.isObject() && right.isObject()) {
            final Set<String> names = new HashSet<>(left.propertyNames());
            names.addAll(right.propertyNames());
            for (final String name : names) {
                final JsonNode a = left.get(name);
                final JsonNode b = right.get(name);
                if (a == null || b == null || !same(a, b)) {
                    return false;
                }
            }
            return true;
        }
        if (left.isArray() && right.isArray()) {
            if (left.size() != right.size()) {
                return false;
            }
            for (int index = 0; index < left.size(); index++) {
                if (!same(left.get(index), right.get(index))) {
                    return false;
                }
            }
            return true;
        }
        return left.equals(right);
    }

    /**
     * Tells whether a path names the {@code id} of an element, which is never set or removed on its own.
     *
     * @param path the path
     * @return {@code true} if its last segment is the property {@code id} right below an element segment
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isElementId(@NotNull final DocumentPath path) {
        final List<DocumentPath.Segment> segments = Objects.requireNonNull(path, "path").segments();
        return segments.size() >= 2 && !segments.getLast().element() && segments.getLast().name().equals("id")
                && segments.get(segments.size() - 2).element();
    }

    /**
     * Writes a value at a path whose parent exists.
     *
     * @param root  the content, changed in place
     * @param path  the path, not the root
     * @param value the value to write, copied, or {@code null} to remove what is there
     * @return {@code true} if it was written; {@code false} if the parent does not exist or is not a container the
     *         last segment enters, the path names an element's id, or a new element does not carry the segment's id
     * @throws NullPointerException     if {@code root} or {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root
     */
    public static boolean write(@NotNull final JsonNode root,
                                @NotNull final DocumentPath path,
                                @Nullable final JsonNode value) {
        Objects.requireNonNull(root, "root");
        final List<DocumentPath.Segment> segments = Objects.requireNonNull(path, "path").segments();
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("A write changes a value inside the content, never the whole content");
        }
        if (isElementId(path)) {
            return false;
        }
        final JsonNode parent = valueAt(root, new DocumentPath(segments.subList(0, segments.size() - 1)));
        return parent != null && put(parent, segments.getLast(), value);
    }

    /**
     * Writes a value at a path, creating the objects and elements above it that are missing, as an undo does that
     * puts back a value whose container someone removed with it.
     *
     * <p>A missing property on the way becomes an empty object, a missing element an object with only its
     * {@code id}. Writing an element's {@code id} creates the element if it is missing and does nothing otherwise;
     * removing it is left to {@link #removeEmptyElement}.
     *
     * @param root  the content, changed in place
     * @param path  the path, not the root
     * @param value the value to write, copied, or {@code null} to remove what is there
     * @return {@code true} if the value is there afterwards; {@code false} if a value on the way is no container the
     *         next segment enters
     * @throws NullPointerException     if {@code root} or {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root
     */
    public static boolean writeCreating(@NotNull final JsonNode root,
                                        @NotNull final DocumentPath path,
                                        @Nullable final JsonNode value) {
        Objects.requireNonNull(root, "root");
        final List<DocumentPath.Segment> segments = Objects.requireNonNull(path, "path").segments();
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("A write changes a value inside the content, never the whole content");
        }
        final boolean elementId = isElementId(path);
        // Every segment but the last leads to a container; for an element's id the last container is the element.
        final int containers = segments.size() - 1;
        if (value == null) {
            final JsonNode parent = valueAt(root, new DocumentPath(segments.subList(0, containers)));
            if (parent == null || elementId) {
                return true;
            }
            return put(parent, segments.getLast(), null);
        }
        JsonNode current = root;
        for (int index = 0; index < containers; index++) {
            final DocumentPath.Segment segment = segments.get(index);
            JsonNode next = child(current, segment);
            if (next == null) {
                final boolean nextIsElement = index + 1 < segments.size() && segments.get(index + 1).element();
                final JsonNode created = segment.element() ? NODES.objectNode().put("id", segment.name())
                        : nextIsElement ? NODES.arrayNode() : NODES.objectNode();
                if (!put(current, segment, created)) {
                    return false;
                }
                next = child(current, segment);
                if (next == null) {
                    return false;
                }
            }
            current = next;
        }
        if (elementId) {
            return current.isObject();
        }
        return put(current, segments.getLast(), value);
    }

    /**
     * Removes an element that holds nothing but its {@code id}, empty objects and empty lists, as an undo does with an
     * element whose values it all took back.
     *
     * <p>The history records no empty list, so one an element was added with stays behind when its values are taken
     * back. Where elements hold elements, the inner ones are removed first.
     *
     * @param root    the content, changed in place
     * @param element the path of the element, ending with an element segment
     * @return {@code true} if the element was removed
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean removeEmptyElement(@NotNull final JsonNode root, @NotNull final DocumentPath element) {
        final List<DocumentPath.Segment> segments = Objects.requireNonNull(element, "element").segments();
        if (segments.isEmpty() || !segments.getLast().element()) {
            return false;
        }
        final JsonNode found = valueAt(root, element);
        if (!(found instanceof final ObjectNode object)) {
            return false;
        }
        for (final String name : object.propertyNames()) {
            if (!name.equals("id") && !empty(object.get(name))) {
                return false;
            }
        }
        final JsonNode parent = valueAt(root, new DocumentPath(segments.subList(0, segments.size() - 1)));
        return parent != null && put(parent, segments.getLast(), null);
    }

    /**
     * Tells whether a value holds no leaf: an empty list, an empty object, or an object of such.
     *
     * @param value the value
     * @return {@code true} if it is an empty list or an object without leaves
     */
    private static boolean empty(@NotNull final JsonNode value) {
        if (!value.isObject()) {
            return value.isArray() && value.isEmpty();
        }
        for (final String name : value.propertyNames()) {
            if (!empty(value.get(name))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Writes or removes the place one segment names inside a container.
     *
     * @param container the container
     * @param segment   the segment
     * @param value     the value, copied, or {@code null} to remove
     * @return {@code true} if done; {@code false} if the container is not one the segment enters or a new element
     *         does not carry the segment's id
     */
    private static boolean put(@NotNull final JsonNode container,
                               @NotNull final DocumentPath.Segment segment,
                               @Nullable final JsonNode value) {
        if (!segment.element()) {
            if (!(container instanceof final ObjectNode object)) {
                return false;
            }
            if (value == null) {
                object.remove(segment.name());
            } else {
                object.set(segment.name(), value.deepCopy());
            }
            return true;
        }
        if (!(container instanceof final ArrayNode array) || !isIdArray(array)) {
            return false;
        }
        if (value != null && !(value.isObject() && value.path("id").isString()
                && value.get("id").stringValue().equals(segment.name()))) {
            return false;
        }
        final int at = indexOf(array, segment.name());
        if (value == null) {
            if (at >= 0) {
                array.remove(at);
            }
        } else if (at < 0) {
            array.add(value.deepCopy());
        } else {
            array.set(at, value.deepCopy());
        }
        return true;
    }

    /**
     * Returns the value one segment names inside a container.
     *
     * @param container the container
     * @param segment   the segment
     * @return the value, or {@code null} if there is none or the container is not one the segment enters
     */
    @Nullable
    private static JsonNode child(@NotNull final JsonNode container, @NotNull final DocumentPath.Segment segment) {
        if (!segment.element()) {
            return container.isObject() ? container.get(segment.name()) : null;
        }
        if (!isIdArray(container)) {
            return null;
        }
        final int at = indexOf((ArrayNode) container, segment.name());
        return at < 0 ? null : container.get(at);
    }

    /**
     * Tells whether a value is an array whose elements are all objects with unique string ids; an empty array is.
     *
     * @param value the value
     * @return {@code true} if element segments enter it
     */
    private static boolean isIdArray(@NotNull final JsonNode value) {
        if (!value.isArray()) {
            return false;
        }
        final Set<String> ids = new HashSet<>();
        for (final JsonNode element : value) {
            if (!element.isObject() || !element.path("id").isString() || !ids.add(element.get("id").stringValue())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds an element by its id.
     *
     * @param array the array
     * @param id    the id
     * @return its index, or {@code -1}
     */
    private static int indexOf(@NotNull final ArrayNode array, @NotNull final String id) {
        for (int index = 0; index < array.size(); index++) {
            final JsonNode found = array.get(index).get("id");
            if (found != null && found.isString() && found.stringValue().equals(id)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Returns a number as a decimal, or {@code null} for a value no decimal holds.
     *
     * @param number the number
     * @return the decimal, or {@code null} for an infinite or not-a-number floating value
     */
    @Nullable
    private static BigDecimal decimal(@NotNull final JsonNode number) {
        if ((number.isDouble() || number.isFloat()) && !Double.isFinite(number.doubleValue())) {
            return null;
        }
        return number.decimalValue();
    }
}
