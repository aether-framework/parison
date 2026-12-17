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

package de.splatgames.parison.server.content.document.release;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Finds the places where two states of a document differ, coarse enough to be taken back one by one.
 *
 * <p>Unlike the history, which records leaves, a value that only one state has is one change with everything in it,
 * and so is an object that lost some properties and got others, since such an object changed its kind and half of it
 * would be no valid value. Lists are entered only if all their elements have an {@code id}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ContentDelta {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ContentDelta() {
    }

    /**
     * Lists the changes that lead from one state to another.
     *
     * @param before the former state
     * @param after  the later state
     * @return the changes, none inside another
     */
    @NotNull
    @Unmodifiable
    public static List<Change> between(@NotNull final JsonNode before, @NotNull final JsonNode after) {
        final List<Change> changes = new ArrayList<>();
        compare(DocumentPath.ROOT, before, after, changes);
        return List.copyOf(changes);
    }

    /**
     * Compares the values at one path.
     *
     * @param path    the path
     * @param before  the former value, or {@code null} for none
     * @param after   the later value, or {@code null} for none
     * @param changes receives the changes
     */
    private static void compare(@NotNull final DocumentPath path,
                                @Nullable final JsonNode before,
                                @Nullable final JsonNode after,
                                @NotNull final List<Change> changes) {
        if (JsonPaths.same(before, after)) {
            return;
        }
        if (before != null && after != null) {
            final Map<String, JsonNode> former = new LinkedHashMap<>();
            final Map<String, JsonNode> later = new LinkedHashMap<>();
            final boolean elements = elementsOf(before, former) && elementsOf(after, later);
            if (elements || (before.isObject() && after.isObject())) {
                if (!elements) {
                    before.properties().forEach(entry -> former.put(entry.getKey(), entry.getValue()));
                    after.properties().forEach(entry -> later.put(entry.getKey(), entry.getValue()));
                }
                final boolean changedKind = !elements && !path.isRoot()
                        && !later.keySet().containsAll(former.keySet())
                        && !former.keySet().containsAll(later.keySet());
                if (!changedKind) {
                    final Set<String> names = new LinkedHashSet<>(former.keySet());
                    names.addAll(later.keySet());
                    for (final String name : names) {
                        compare(elements ? path.element(name) : path.property(name), former.get(name),
                                later.get(name), changes);
                    }
                    return;
                }
            }
        }
        changes.add(new Change(path, before, after));
    }

    /**
     * Collects the elements of a list by their ids.
     *
     * @param value    the value
     * @param elements receives the elements
     * @return {@code true} if the value is a list whose elements all have an id of their own
     */
    private static boolean elementsOf(@NotNull final JsonNode value, @NotNull final Map<String, JsonNode> elements) {
        if (!value.isArray()) {
            return false;
        }
        for (final JsonNode element : value) {
            if (!element.path("id").isString() || elements.put(element.get("id").stringValue(), element) != null) {
                elements.clear();
                return false;
            }
        }
        return true;
    }

    /**
     * One change of a document.
     *
     * @param path   the place
     * @param before the former value, or {@code null} for none
     * @param after  the later value, or {@code null} for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Change(@NotNull DocumentPath path, @Nullable JsonNode before, @Nullable JsonNode after) {
    }
}
