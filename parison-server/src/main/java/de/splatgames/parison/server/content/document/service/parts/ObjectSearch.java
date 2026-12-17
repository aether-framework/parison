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

package de.splatgames.parison.server.content.document.service.parts;

import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.content.document.persistence.ObjectNameStore;
import de.splatgames.parison.server.content.document.service.DocumentService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The rules, bounds and results of searching the objects of a document stored in parts by name.
 *
 * <h2>What is searched</h2>
 * An object is found by three texts: its {@code name}, its class ({@code type}) and its display name, the first
 * non-blank text property of {@link #DISPLAY_PROPERTIES}, in that order. Properties are read in either form a module
 * may store them: an object from property name to value, or a list of {@code {"name": ..., "value": ...}} entries
 * whose {@code type} is absent or {@code string}, as Tiled writes them. A name written for machines also counts in
 * words, {@code chimney_market_inn} as {@code chimney market inn}, as a view shows it. Other properties, numbers and
 * booleans are not searched.
 *
 * <h2>Matching</h2>
 * The texts and the query are compared {@linkplain #fold(String) folded}: in Unicode normalization form NFC with their
 * case folded, as names of folders and documents are compared, so {@code STRASSE} finds {@code Straße} and Japanese
 * text finds itself. An object matches when one of its folded texts contains the folded query.
 *
 * <h2>Where</h2>
 * The texts live in a name index that every write of a bucket keeps in step, so a search reads the index alone and
 * never a bucket; see {@link ObjectNameIndex}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentService#searchObjects
 */
public final class ObjectSearch {

    /**
     * The longest query, in code points.
     */
    public static final int MAX_QUERY_LENGTH = 100;

    /**
     * The most results one search returns.
     */
    public static final int MAX_LIMIT = 200;

    /**
     * The number of results a search returns when it names no limit.
     */
    public static final int DEFAULT_LIMIT = 50;

    /**
     * The most layers one search names; a search that names none searches every layer, however many there are.
     */
    public static final int MAX_LAYERS = 256;

    /**
     * The longest stored name, class or display name, in characters; longer texts are cut.
     */
    public static final int MAX_TEXT = 255;

    /**
     * The property names that hold an object's display name, in the order they are preferred.
     */
    @NotNull
    @Unmodifiable
    public static final List<String> DISPLAY_PROPERTIES = List.of("displayName", "display_name", "title", "label");

    /**
     * The longest folded piece of a search text, in characters; four pieces and their separators fit the column.
     */
    static final int MAX_PIECE = 250;

    /**
     * The longest object id the index keeps; an object with a longer id cannot be read.
     */
    static final int MAX_ID = 64;

    /**
     * Separates the pieces of a search text; a query never needs to match across it.
     */
    private static final String SEPARATOR = "\n";

    /**
     * Prevents instantiation; the class only holds the rules and records.
     */
    private ObjectSearch() {
    }

    /**
     * Folds a text for comparison: NFC, case folded, NFC again, as names of folders and documents are compared.
     *
     * @param text the text
     * @return the folded text
     * @throws NullPointerException if {@code text} is {@code null}
     * @see EntryNames#key(String)
     */
    @NotNull
    public static String fold(@NotNull final String text) {
        return EntryNames.key(text);
    }

    /**
     * Returns the SQL {@code LIKE} pattern, with {@code !} as the escape character, that a search text containing a
     * query matches.
     *
     * @param query the query as sent; surrounding white space is ignored
     * @return the pattern over the folded search text
     * @throws NullPointerException if {@code query} is {@code null}
     */
    @NotNull
    public static String likePattern(@NotNull final String query) {
        final String folded = fold(query.strip());
        return "%" + folded.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    /**
     * Describes the objects of one bucket as rows of the name index.
     *
     * <p>Nothing here throws for content it cannot read. An object that is not a JSON object, whose id is empty or
     * longer than {@value #MAX_ID} characters, or whose anchor is not two finite numbers {@code x} and {@code y}, is
     * left out; a bucket that is not a JSON object has no objects. Either way the rows end with a
     * {@linkplain ObjectNameStore.Row#marker marker}, which the search counts as a skipped bucket.
     *
     * @param key    the bucket's key, {@code <kind>/<layer>/<bx>,<by>}
     * @param kind   the bucket's object kind
     * @param layer  the bucket's layer
     * @param bucket the bucket's content, or {@code null} if it could not be parsed
     * @return the rows, one per readable object, and a marker if anything could not be read
     */
    @NotNull
    @Unmodifiable
    public static List<ObjectNameStore.Row> rows(@NotNull final String key,
                                                 @NotNull final String kind,
                                                 @NotNull final String layer,
                                                 @Nullable final JsonNode bucket) {
        final List<ObjectNameStore.Row> rows = new ArrayList<>();
        if (bucket == null || !bucket.isObject()) {
            rows.add(ObjectNameStore.Row.marker(key, kind, layer));
            return List.copyOf(rows);
        }
        boolean unreadable = false;
        for (final Map.Entry<String, JsonNode> entry : bucket.properties()) {
            final ObjectNameStore.Row row = row(key, kind, layer, entry.getKey(), entry.getValue());
            if (row == null) {
                unreadable = true;
            } else {
                rows.add(row);
            }
        }
        if (unreadable) {
            rows.add(ObjectNameStore.Row.marker(key, kind, layer));
        }
        return List.copyOf(rows);
    }

    /**
     * Describes one object as a row of the name index.
     *
     * @param key    the bucket's key
     * @param kind   the bucket's object kind
     * @param layer  the bucket's layer
     * @param id     the object's id
     * @param object the object as stored
     * @return the row, or {@code null} if the object cannot be read
     */
    @Nullable
    private static ObjectNameStore.Row row(@NotNull final String key,
                                           @NotNull final String kind,
                                           @NotNull final String layer,
                                           @NotNull final String id,
                                           @NotNull final JsonNode object) {
        if (id.isEmpty() || id.length() > MAX_ID || !object.isObject()) {
            return null;
        }
        final JsonNode x = object.get("x");
        final JsonNode y = object.get("y");
        if (x == null || y == null || !x.isNumber() || !y.isNumber() || !Double.isFinite(x.doubleValue())
                || !Double.isFinite(y.doubleValue())) {
            return null;
        }
        final String name = text(object.get("name"));
        final String type = text(object.get("type"));
        final String display = displayName(object.get("properties"));
        return new ObjectNameStore.Row(key, id, kind, layer, x.doubleValue(), y.doubleValue(), cut(name, MAX_TEXT),
                cut(type, MAX_TEXT), cut(display, MAX_TEXT), searchText(name, type, display));
    }

    /**
     * Returns the folded text a search compares for an object's texts.
     *
     * @param name    the object's name, or {@code null}
     * @param type    the object's class, or {@code null}
     * @param display the object's display name, or {@code null}
     * @return the folded pieces joined by line breaks: the name, the class, the display name and, when it differs,
     *         the name in words
     */
    @NotNull
    static String searchText(@Nullable final String name,
                             @Nullable final String type,
                             @Nullable final String display) {
        final StringBuilder text = new StringBuilder();
        text.append(piece(name)).append(SEPARATOR).append(piece(type)).append(SEPARATOR).append(piece(display));
        if (name != null) {
            final String words = words(name);
            if (!words.equals(name)) {
                text.append(SEPARATOR).append(piece(words));
            }
        }
        return text.toString();
    }

    /**
     * Returns a name written for machines in words: underscores and hyphens become spaces and words joined in camel
     * case are parted, so {@code chimney_market_inn} and {@code chimneyMarketInn} read {@code chimney market inn}.
     *
     * @param name the name
     * @return the words, or the name itself if it holds none of those joints
     */
    @NotNull
    static String words(@NotNull final String name) {
        return name.replaceAll("([\\p{Ll}0-9])(\\p{Lu})", "$1 $2").replaceAll("[_-]+", " ").replaceAll("\\s+", " ")
                .strip();
    }

    /**
     * Returns the display name of an object's properties: the first non-blank text of {@link #DISPLAY_PROPERTIES}.
     *
     * @param properties the object's properties, as an object or as a list of entries, or {@code null}
     * @return the display name without surrounding white space, or {@code null} if there is none
     */
    @Nullable
    static String displayName(@Nullable final JsonNode properties) {
        if (properties == null) {
            return null;
        }
        for (final String wanted : DISPLAY_PROPERTIES) {
            if (properties.isObject()) {
                final String value = text(properties.get(wanted));
                if (value != null) {
                    return value;
                }
            } else if (properties.isArray()) {
                for (final JsonNode entry : properties) {
                    if (!entry.isObject() || !wanted.equals(text(entry.get("name")))) {
                        continue;
                    }
                    final JsonNode type = entry.get("type");
                    final String value = text(entry.get("value"));
                    if (value != null && (type == null || type.isNull() || "string".equals(text(type)))) {
                        return value;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Returns a node's text without surrounding white space.
     *
     * @param node the node, or {@code null}
     * @return the text, or {@code null} if the node is no string or blank
     */
    @Nullable
    private static String text(@Nullable final JsonNode node) {
        if (node == null || !node.isString()) {
            return null;
        }
        final String value = node.stringValue().strip();
        return value.isEmpty() ? null : value;
    }

    /**
     * Returns one folded piece of a search text.
     *
     * @param text the text, or {@code null}
     * @return the folded text, cut to {@value #MAX_PIECE} characters; empty for {@code null}
     */
    @NotNull
    private static String piece(@Nullable final String text) {
        if (text == null) {
            return "";
        }
        final String folded = fold(text).replace(SEPARATOR, " ");
        return Objects.requireNonNull(cut(folded, MAX_PIECE));
    }

    /**
     * Cuts a text to a length, never inside a surrogate pair.
     *
     * @param text   the text, or {@code null}
     * @param length the most characters
     * @return the text, or its beginning
     */
    @Nullable
    static String cut(@Nullable final String text, final int length) {
        if (text == null || text.length() <= length) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(length - 1)) ? length - 1 : length;
        return text.substring(0, end);
    }

    /**
     * Checks the layers a search names.
     *
     * @param layers the layers, or {@code null} for every layer
     * @return {@code null} if they are fine, else why they are refused
     */
    @Nullable
    public static String layerProblem(@Nullable final List<String> layers) {
        if (layers == null) {
            return null;
        }
        if (layers.size() > MAX_LAYERS) {
            return "A search names at most " + MAX_LAYERS + " layers; it names " + layers.size() + ". Leave the "
                    + "layers out to search every layer";
        }
        for (final String layer : layers) {
            if (!Grid.isLayerId(layer)) {
                return "The layer " + layer + " is no valid layer id: 1 to 64 letters, digits and . _ : -";
            }
        }
        return null;
    }

    /**
     * One object a search found: what a list of found objects shows.
     *
     * @param layer       the layer the object lies in
     * @param id          the object's id
     * @param name        the object's name, or {@code null}
     * @param type        the object's class, or {@code null}
     * @param displayName the object's display name, or {@code null}
     * @param x           the anchor's x
     * @param y           the anchor's y
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(@NotNull String layer,
                        @NotNull String id,
                        @Nullable String name,
                        @Nullable String type,
                        @Nullable String displayName,
                        double x,
                        double y) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Found {
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * The objects a search found.
     *
     * @param results   the objects, by layer and then by id
     * @param truncated whether more objects match than the limit let through
     * @param version   the document version the search answers
     * @param skipped   the number of buckets of the searched layers the index could not read in full
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Result(@NotNull @Unmodifiable List<Found> results, boolean truncated, long version, int skipped) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if {@code results} is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Result {
            results = List.copyOf(results);
        }
    }
}
