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

package de.splatgames.parison.server.common.json;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

/**
 * Reads and writes the compact JSON text that small structured columns hold: lists of ids, preference objects,
 * resume points.
 *
 * <p>The text is always written compact, so equal values are stored identically and the stored size is what a limit
 * counts. Reading tolerates nothing: text that is not the expected JSON means the database was changed by hand, and
 * the reader says so with an {@link IllegalStateException}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JsonText {

    /**
     * Reads and writes the text.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Prevents instantiation; the class only holds functions.
     */
    private JsonText() {
    }

    /**
     * Writes a tree as compact JSON text.
     *
     * @param tree the tree
     * @return the text
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    public static String write(@NotNull final JsonNode tree) {
        return MAPPER.writeValueAsString(Objects.requireNonNull(tree, "tree"));
    }

    /**
     * Returns the size of a tree's compact JSON text in UTF-8 bytes.
     *
     * @param tree the tree
     * @return the number of bytes
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    public static int size(@NotNull final JsonNode tree) {
        return write(tree).getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * Parses stored JSON text.
     *
     * @param text the stored text
     * @return the tree
     * @throws NullPointerException  if {@code text} is {@code null}
     * @throws IllegalStateException if the text is not JSON
     */
    @NotNull
    public static JsonNode read(@NotNull final String text) {
        try {
            return MAPPER.readTree(Objects.requireNonNull(text, "text"));
        } catch (final JacksonException exception) {
            throw new IllegalStateException("A stored value is not valid JSON", exception);
        }
    }

    /**
     * Writes a list of texts as a compact JSON array.
     *
     * @param values the texts
     * @return the JSON text
     * @throws NullPointerException if {@code values} is or contains {@code null}
     */
    @NotNull
    public static String writeStrings(@NotNull final List<String> values) {
        final ArrayNode array = MAPPER.createArrayNode();
        for (final String value : Objects.requireNonNull(values, "values")) {
            array.add(Objects.requireNonNull(value, "value"));
        }
        return write(array);
    }

    /**
     * Reads a list of texts from a compact JSON array.
     *
     * @param text the JSON text, or {@code null}
     * @return the texts in their order, or {@code null} if {@code text} is {@code null}
     * @throws IllegalStateException if the text is not a JSON array of strings
     */
    @Nullable
    @Unmodifiable
    public static List<String> readStrings(@Nullable final String text) {
        if (text == null) {
            return null;
        }
        final JsonNode tree = read(text);
        if (!tree.isArray()) {
            throw new IllegalStateException("A stored list is not a JSON array");
        }
        final List<String> values = new ArrayList<>(tree.size());
        for (final JsonNode element : tree) {
            if (!element.isString()) {
                throw new IllegalStateException("A stored list holds something other than text");
            }
            values.add(element.asString());
        }
        return List.copyOf(values);
    }
}
