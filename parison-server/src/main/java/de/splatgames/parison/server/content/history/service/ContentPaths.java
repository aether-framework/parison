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
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Writes and reads the normalized paths that name a place in document content.
 *
 * <h2>Form</h2>
 * A path is empty for the whole content, or a sequence of segments, each introduced by {@code /}:
 * <ul>
 *   <li>a <em>property</em> segment is the property name, with {@code ~} written as {@code ~0}, {@code /} as
 *       {@code ~1} and an opening brace as {@code ~2}, so it never starts with a brace;</li>
 *   <li>an <em>element</em> segment names an element of an array whose elements are all objects with a unique string
 *       {@code id}: the id in braces, with {@code ~} written as {@code ~0} and {@code /} as {@code ~1}.</li>
 * </ul>
 * For example, the Japanese text of the entry with id {@code 019a} is {@code /entries/{019a}/texts/ja/text}. Other
 * arrays are never entered, so a path has no index segments. Every place has exactly one path: {@link #parse} accepts
 * only the form {@link #format} writes, and the two are inverse.
 *
 * <h2>Prefixes</h2>
 * Because {@code /} occurs only between segments, the places at or below a path {@code p} are exactly the paths
 * equal to {@code p} and those starting with {@code p + "/"}. Those starting with {@code p + "/"} sort, in any order
 * that compares text character by character or byte by byte, at or after {@link #childFloor} and before
 * {@link #upperBound}, which lets a database read them with one range of an index.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContentDiff
 */
public final class ContentPaths {

    /**
     * The path of the whole content.
     */
    public static final String ROOT = "";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ContentPaths() {
    }

    /**
     * Returns the path of a property of the object at a path.
     *
     * @param parent the path of the object
     * @param name   the property name
     * @return the path of the property
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String property(@NotNull final String parent, @NotNull final String name) {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(name, "name");
        return parent + "/" + escape(name, true);
    }

    /**
     * Returns the path of the element with an id of the array at a path.
     *
     * @param parent the path of the array
     * @param id     the element's id
     * @return the path of the element
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String element(@NotNull final String parent, @NotNull final String id) {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(id, "id");
        return parent + "/{" + escape(id, false) + "}";
    }

    /**
     * Writes segments as a path.
     *
     * @param segments the segments from the root down
     * @return the path; {@link #ROOT} for no segments
     * @throws NullPointerException if {@code segments} or one of them is {@code null}
     */
    @NotNull
    public static String format(@NotNull final List<Segment> segments) {
        Objects.requireNonNull(segments, "segments");
        String path = ROOT;
        for (final Segment segment : segments) {
            Objects.requireNonNull(segment, "segment");
            path = segment.element() ? element(path, segment.name()) : property(path, segment.name());
        }
        return path;
    }

    /**
     * Reads a path into its segments.
     *
     * @param path the path
     * @return the segments from the root down; empty for {@link #ROOT}
     * @throws NullPointerException     if {@code path} is {@code null}
     * @throws IllegalArgumentException if the text is not a path in the form {@link #format} writes, with a message
     *                                  that names the problem
     */
    @NotNull
    @Unmodifiable
    public static List<Segment> parse(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        if (path.isEmpty()) {
            return List.of();
        }
        if (path.charAt(0) != '/') {
            throw new IllegalArgumentException("A path starts with '/'; \"" + path + "\" does not");
        }
        final List<Segment> segments = new ArrayList<>();
        int start = 1;
        while (true) {
            final int end = path.indexOf('/', start);
            final String text = end < 0 ? path.substring(start) : path.substring(start, end);
            segments.add(segment(text, path));
            if (end < 0) {
                return List.copyOf(segments);
            }
            start = end + 1;
        }
    }

    /**
     * Returns the lowest path strictly below a path: every path below it is at least this.
     *
     * @param path the path
     * @return {@code path + "/"}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public static String childFloor(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return path + "/";
    }

    /**
     * Returns a text that every path at or below a path sorts before.
     *
     * <p>{@code 0} is the character after {@code /}, so {@code path + "0"} is greater than {@code path + "/" + x} for
     * every {@code x}.
     *
     * @param path the path
     * @return {@code path + "0"}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public static String upperBound(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return path + "0";
    }

    /**
     * Tells whether a path lies at or below another.
     *
     * @param path   the path to test
     * @param prefix the path it may lie under
     * @return {@code true} if {@code path} equals {@code prefix} or starts with {@code prefix + "/"}
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean isWithin(@NotNull final String path, @NotNull final String prefix) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(prefix, "prefix");
        return path.equals(prefix) || path.startsWith(childFloor(prefix));
    }

    /**
     * Reads one segment.
     *
     * @param text the segment's text, without its leading {@code /}
     * @param path the whole path, for messages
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
     * @param property whether a property name is escaped, which escapes braces as well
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
     * @param property whether a property name is read, which may contain {@code ~2} but no raw brace
     * @param path     the whole path, for messages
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
