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

package de.splatgames.parison.module.api.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The place of one value in a document's content, in the form Parison's history records it.
 *
 * <p>A path names a value by the property names and element ids that lead to it from the root of the content, never by
 * an array index, so it keeps naming the same value when other elements are added, removed or reordered. Tools name
 * the values they change with it, the history lists changes by it, and module scopes resolve it to the scope values a
 * change touches.
 *
 * <h2>Form</h2>
 * The text of the root is empty. Every other path is a sequence of segments, each introduced by {@code /}:
 * <ul>
 *   <li>a <em>property</em> segment is the property name, with {@code ~} written as {@code ~0}, {@code /} as
 *       {@code ~1} and an opening brace as {@code ~2}, so it never starts with a brace;</li>
 *   <li>an <em>element</em> segment names the element of an array whose elements are all objects with a unique string
 *       {@code id}: the id in braces, with {@code ~} written as {@code ~0} and {@code /} as {@code ~1}.</li>
 * </ul>
 * Arrays whose elements have no ids are never entered: a path ends at such an array, which is one value. Every place
 * has exactly one text: {@link #parse(String)} accepts only the form {@link #toString()} writes, and the two are
 * inverse.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=buildDocumentPath :
 * final DocumentPath text = DocumentPath.ROOT.property("entries").element("019a").property("texts")
 *         .property("ja").property("text");
 * final String written = text.toString(); // "/entries/{019a}/texts/ja/text"
 * final DocumentPath read = DocumentPath.parse(written); // equal to text
 * }
 *
 * <p>Instances are immutable and thread-safe; equal paths have equal segments.
 *
 * @param segments the segments from the root down; empty for the root
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DocumentPath(@NotNull @Unmodifiable List<Segment> segments) {

    /**
     * The path of the whole content.
     */
    @NotNull
    public static final DocumentPath ROOT = new DocumentPath(List.of());

    /**
     * Copies the segments.
     *
     * @throws NullPointerException if {@code segments} or one of them is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentPath {
        segments = List.copyOf(segments);
    }

    /**
     * Reads a path from its text.
     *
     * @param text the text, empty for the root
     * @return the path
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if the text is not a path in the form {@link #toString()} writes; the message
     *                                  names the problem
     */
    @NotNull
    @Contract(pure = true)
    public static DocumentPath parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return ROOT;
        }
        if (text.charAt(0) != '/') {
            throw new IllegalArgumentException("A path starts with '/'; \"" + text + "\" does not");
        }
        final List<Segment> segments = new ArrayList<>();
        int start = 1;
        while (true) {
            final int end = text.indexOf('/', start);
            final String segment = end < 0 ? text.substring(start) : text.substring(start, end);
            segments.add(segment(segment, text));
            if (end < 0) {
                return new DocumentPath(segments);
            }
            start = end + 1;
        }
    }

    /**
     * Returns the path of a property of the object at this path.
     *
     * @param name the property name, any text
     * @return the longer path
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public DocumentPath property(@NotNull final String name) {
        return this.plus(new Segment(name, false));
    }

    /**
     * Returns the path of the element with an id of the array at this path.
     *
     * @param id the element's id, the value of its {@code id} property
     * @return the longer path
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public DocumentPath element(@NotNull final String id) {
        return this.plus(new Segment(id, true));
    }

    /**
     * Tells whether this is the path of the whole content.
     *
     * @return {@code true} if the path has no segments
     */
    @Contract(pure = true)
    public boolean isRoot() {
        return this.segments.isEmpty();
    }

    /**
     * Tells whether this path lies at or below another.
     *
     * @param prefix the path this one may lie under
     * @return {@code true} if this path equals {@code prefix} or continues it
     * @throws NullPointerException if {@code prefix} is {@code null}
     */
    @Contract(pure = true)
    public boolean isWithin(@NotNull final DocumentPath prefix) {
        Objects.requireNonNull(prefix, "prefix");
        return this.segments.size() >= prefix.segments.size()
                && this.segments.subList(0, prefix.segments.size()).equals(prefix.segments);
    }

    /**
     * Returns the text of the path, the form the history stores.
     *
     * @return the text; empty for the root
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder();
        for (final Segment segment : this.segments) {
            text.append('/');
            if (segment.element()) {
                text.append('{').append(escape(segment.name(), false)).append('}');
            } else {
                text.append(escape(segment.name(), true));
            }
        }
        return text.toString();
    }

    /**
     * Returns this path with one more segment.
     *
     * @param segment the segment
     * @return the longer path
     */
    @NotNull
    private DocumentPath plus(@NotNull final Segment segment) {
        final List<Segment> longer = new ArrayList<>(this.segments.size() + 1);
        longer.addAll(this.segments);
        longer.add(segment);
        return new DocumentPath(longer);
    }

    /**
     * Reads one segment.
     *
     * @param text the segment's text, without its leading {@code /}
     * @param path the whole text, for messages
     * @return the segment
     * @throws IllegalArgumentException if the segment is malformed
     */
    @NotNull
    private static Segment segment(@NotNull final String text, @NotNull final String path) {
        if (!text.isEmpty() && text.charAt(0) == '{') {
            if (text.length() < 2 || text.charAt(text.length() - 1) != '}') {
                throw new IllegalArgumentException("The element segment \"" + text + "\" of \"" + path + "\" does "
                        + "not end with '}'");
            }
            return new Segment(unescape(text.substring(1, text.length() - 1), false, path), true);
        }
        return new Segment(unescape(text, true, path), false);
    }

    /**
     * Escapes a property name or an id for a segment.
     *
     * @param text     the name or id
     * @param property whether a property name is escaped, which escapes an opening brace as well
     * @return the escaped text
     */
    @NotNull
    private static String escape(@NotNull final String text, final boolean property) {
        final StringBuilder escaped = new StringBuilder(text.length() + 4);
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '~') {
                escaped.append("~0");
            } else if (character == '/') {
                escaped.append("~1");
            } else if (character == '{' && property) {
                escaped.append("~2");
            } else {
                escaped.append(character);
            }
        }
        return escaped.toString();
    }

    /**
     * Reverses {@link #escape}, accepting only the escapes it writes.
     *
     * @param text     the escaped text
     * @param property whether a property name is read, which may contain {@code ~2} but no raw opening brace
     * @param path     the whole text, for messages
     * @return the name or id
     * @throws IllegalArgumentException if the text has an unknown escape or a character that must be escaped
     */
    @NotNull
    private static String unescape(@NotNull final String text, final boolean property, @NotNull final String path) {
        final StringBuilder plain = new StringBuilder(text.length());
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (character == '{' && property) {
                throw new IllegalArgumentException("A property name in \"" + path + "\" has an opening brace "
                        + "that is not written as ~2");
            }
            if (character != '~') {
                plain.append(character);
                index++;
                continue;
            }
            final char code = index + 1 < text.length() ? text.charAt(index + 1) : ' ';
            if (code == '0') {
                plain.append('~');
            } else if (code == '1') {
                plain.append('/');
            } else if (code == '2' && property) {
                plain.append('{');
            } else {
                throw new IllegalArgumentException("\"" + path + "\" has an unknown escape after '~'; write '~' as "
                        + "~0, '/' as ~1" + (property ? " and '{' as ~2" : ""));
            }
            index += 2;
        }
        return plain.toString();
    }

    /**
     * One step of a path: a property of an object, or the element with an id of an array.
     *
     * @param name    the property name or the element's id, unescaped
     * @param element {@code true} for an element of an array, {@code false} for a property
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Segment(@NotNull String name, boolean element) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Segment {
            Objects.requireNonNull(name, "name");
        }
    }
}
