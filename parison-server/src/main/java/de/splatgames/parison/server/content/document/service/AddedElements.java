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

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.content.document.guard.DocumentChange;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

/**
 * The whole elements a write adds that another document's right grants its writer, such as the row of a new line in a
 * table of texts.
 *
 * <p>An element counts when it has an id, the stored content has no element with that id at its place, and the type's
 * delegate names a document the writer may change. Of nested new elements only the outermost is asked for: it comes
 * with everything it holds. Elements that existed before, and everything outside elements, never count.
 *
 * @param places the places of the elements, each ending in an id
 * @author Erik Pförtner
 * @since 0.1.0
 */
record AddedElements(@NotNull @Unmodifiable Set<DocumentPath> places) {

    /**
     * Copies the places.
     *
     * @throws NullPointerException if {@code places} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    AddedElements {
        places = Set.copyOf(Objects.requireNonNull(places, "places"));
    }

    /**
     * Finds the granted elements among the changes of a write.
     *
     * @param stored  the stored content
     * @param changes every change of the write
     * @param granted whether another document's right lets the writer add the element at a place
     * @return the granted elements
     */
    @NotNull
    static AddedElements of(@NotNull final JsonNode stored,
                            @NotNull final List<DocumentChange> changes,
                            @NotNull final Predicate<DocumentPath> granted) {
        final Set<DocumentPath> asked = new HashSet<>();
        final Set<DocumentPath> places = new HashSet<>();
        for (final DocumentChange change : changes) {
            if (change instanceof final DocumentChange.Leaf leaf) {
                final DocumentPath added = outermostNew(stored, leaf.path());
                if (added != null && asked.add(added) && granted.test(added)) {
                    places.add(added);
                }
            }
        }
        return new AddedElements(places);
    }

    /**
     * Tells whether a change lies in a granted element.
     *
     * @param change the change
     * @return {@code true} if it does
     */
    boolean holds(@NotNull final DocumentChange change) {
        return !this.places.isEmpty() && change instanceof final DocumentChange.Leaf leaf
                && around(leaf.path(), this.places);
    }

    /**
     * Returns a content without the granted elements, to judge the rest of the write by itself.
     *
     * @param content the written content
     * @return a copy without the elements, or {@code content} itself if none is granted
     */
    @NotNull
    JsonNode without(@NotNull final JsonNode content) {
        if (this.places.isEmpty()) {
            return content;
        }
        final JsonNode rest = content.deepCopy();
        for (final DocumentPath place : this.places) {
            final List<DocumentPath.Segment> segments = place.segments();
            JsonNode parent = rest;
            for (final DocumentPath.Segment segment : segments.subList(0, segments.size() - 1)) {
                parent = parent == null ? null : child(parent, segment);
            }
            if (parent instanceof final ArrayNode elements) {
                final int index = indexOf(elements, segments.getLast().name());
                if (index >= 0) {
                    elements.remove(index);
                }
            }
        }
        return rest;
    }

    /**
     * Returns the outermost element around a place that the stored content does not have.
     *
     * @param stored the stored content
     * @param place  the place
     * @return the place of the element, or {@code null} if the first thing missing on the way is no element
     */
    @Nullable
    private static DocumentPath outermostNew(@NotNull final JsonNode stored, @NotNull final DocumentPath place) {
        final List<DocumentPath.Segment> segments = place.segments();
        JsonNode node = stored;
        for (int depth = 0; depth < segments.size(); depth++) {
            final DocumentPath.Segment segment = segments.get(depth);
            final JsonNode next = child(node, segment);
            if (next == null) {
                return segment.element() && node.isArray() ? new DocumentPath(segments.subList(0, depth + 1)) : null;
            }
            node = next;
        }
        return null;
    }

    /**
     * Tells whether one of the elements holds a place.
     *
     * @param place    the place
     * @param elements the places of the elements
     * @return {@code true} if the place lies in one of them
     */
    private static boolean around(@NotNull final DocumentPath place, @NotNull final Set<DocumentPath> elements) {
        final List<DocumentPath.Segment> segments = place.segments();
        final List<DocumentPath.Segment> walked = new ArrayList<>(segments.size());
        for (final DocumentPath.Segment segment : segments) {
            walked.add(segment);
            if (segment.element() && elements.contains(new DocumentPath(walked))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the child of a node on a path.
     *
     * @param node    the node
     * @param segment the next segment of the path
     * @return the child, or {@code null} if the node has none there
     */
    @Nullable
    private static JsonNode child(@NotNull final JsonNode node, @NotNull final DocumentPath.Segment segment) {
        if (!segment.element()) {
            return node.get(segment.name());
        }
        final int index = node.isArray() ? indexOf(node, segment.name()) : -1;
        return index < 0 ? null : node.get(index);
    }

    /**
     * Returns the index of the element with an id.
     *
     * @param elements the array
     * @param id       the id
     * @return the index, or -1 if no element has the id
     */
    private static int indexOf(@NotNull final JsonNode elements, @NotNull final String id) {
        for (int index = 0; index < elements.size(); index++) {
            final JsonNode found = elements.get(index).path("id");
            if (found.isString() && found.stringValue().equals(id)) {
                return index;
            }
        }
        return -1;
    }
}
