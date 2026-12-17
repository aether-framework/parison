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

package de.splatgames.parison.module.api.format;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Paths between the files of an export or an import, as formats write them into each other: a map naming its tileset
 * as {@code ../Tilesets/forest.tsx}, a tileset naming its image as {@code ../Images/forest.png}.
 *
 * <p>A <em>project path</em> names a file or directory from the top of an export or an upload: its segments joined
 * by {@code /}, with no leading {@code /}, no empty segment and no {@code .} or {@code ..}, such as
 * {@code Tilesets/forest.tsx}. The empty text is the top itself. A <em>relative path</em> is what a file writes to
 * name another one: segments joined by {@code /}, where {@code ..} goes up a directory and {@code .} stays.
 *
 * <p>{@link FormatAssets} and {@link DocumentLinks} answer with these paths, so a format rarely needs this class; it
 * is public for formats that compute paths of their own, such as a world file naming the maps of a directory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormatAssets
 * @see DocumentLinks
 */
public final class ProjectPaths {

    /**
     * The most characters a relative path may have to be resolved; longer text names nothing.
     */
    public static final int MAX_LENGTH = 1024;

    /**
     * Prevents instantiation; the class only holds functions.
     */
    private ProjectPaths() {
    }

    /**
     * Resolves a relative path against a directory, as a file in that directory means it.
     *
     * <p>Empty segments and {@code .} are skipped, and {@code ..} removes the segment before it. The text names
     * nothing, and the answer is empty, when it is blank or longer than {@value #MAX_LENGTH} characters, starts with
     * {@code /}, contains a backslash, a control character or a {@code :} (an absolute Windows path or a URL such as
     * {@code https://}), or goes up above the top. Resolving {@code ../Images/forest.png} against {@code Tilesets}
     * gives {@code Images/forest.png}; resolving {@code ../forest.png} against the top gives nothing.
     *
     * @param directory the project path of the directory the relative path starts from; empty for the top
     * @param relative  the relative path
     * @return the project path it names, or empty if it names nothing in the project
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<String> resolve(@NotNull final String directory, @NotNull final String relative) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(relative, "relative");
        if (relative.isBlank() || relative.length() > MAX_LENGTH || relative.startsWith("/")) {
            return Optional.empty();
        }
        for (int index = 0; index < relative.length(); index++) {
            final char character = relative.charAt(index);
            if (character == '\\' || character == ':' || character < ' ' || character == 0x7f) {
                return Optional.empty();
            }
        }
        final Deque<String> segments = new ArrayDeque<>(segments(directory));
        for (final String segment : relative.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".")) {
                continue;
            }
            if (segment.equals("..")) {
                if (segments.isEmpty()) {
                    return Optional.empty();
                }
                segments.removeLast();
            } else {
                segments.addLast(segment);
            }
        }
        if (segments.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(String.join("/", segments));
    }

    /**
     * Returns the relative path from a directory to a project path, as a file in that directory writes it.
     *
     * <p>From {@code Tilesets} to {@code Images/forest.png} the path is {@code ../Images/forest.png}; from the top it
     * is {@code Images/forest.png} itself.
     *
     * @param directory the project path of the directory; empty for the top
     * @param target    the project path of the file or directory to name; not empty
     * @return the relative path, never starting with {@code /}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code target} is empty
     */
    @NotNull
    public static String relativize(@NotNull final String directory, @NotNull final String target) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(target, "target");
        final List<String> from = segments(directory);
        final List<String> to = segments(target);
        if (to.isEmpty()) {
            throw new IllegalArgumentException("A relative path names a file or directory, not the top");
        }
        int common = 0;
        while (common < from.size() && common < to.size() - 1 && from.get(common).equals(to.get(common))) {
            common++;
        }
        final List<String> result = new ArrayList<>();
        for (int index = common; index < from.size(); index++) {
            result.add("..");
        }
        result.addAll(to.subList(common, to.size()));
        return String.join("/", result);
    }

    /**
     * Returns the directory of a project path.
     *
     * @param path the project path
     * @return everything before its last {@code /}, or the empty text for a path of one segment
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String parent(@NotNull final String path) {
        final int slash = Objects.requireNonNull(path, "path").lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    /**
     * Joins a directory and a path below it.
     *
     * @param directory the project path of the directory; empty for the top
     * @param below     a path below it, such as a path of a {@link FileSet}; empty for the directory itself
     * @return the project path
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String join(@NotNull final String directory, @NotNull final String below) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(below, "below");
        if (directory.isEmpty()) {
            return below;
        }
        return below.isEmpty() ? directory : directory + "/" + below;
    }

    /**
     * Returns the directory that a path of a format's {@link FileSet} starts from, below the format's own place.
     *
     * @param place the project path of the format's own place; empty for the top
     * @param from  a path of the format's file set, such as {@code chunks/0-0.tmx}, or {@code null} for the own place
     * @return the project path of the directory that holds the file at {@code from}
     * @throws NullPointerException if {@code place} is {@code null}
     * @throws IllegalArgumentException if {@code from} is not a path a {@link FileSet} allows, for example one with a
     *                                  {@code ..} segment
     */
    @NotNull
    public static String directory(@NotNull final String place, @Nullable final String from) {
        Objects.requireNonNull(place, "place");
        if (from == null) {
            return place;
        }
        final String problem = FileSet.pathProblem(from);
        if (problem != null) {
            throw new IllegalArgumentException("The path \"" + from + "\" of the format's files is invalid: "
                    + problem);
        }
        return join(place, parent(from));
    }

    /**
     * Returns the key of a project path, under which two paths name the same place: each name in normalization form
     * NFC, upper-cased and then lower-cased in the root locale, and in NFC again, as the project's tree compares the
     * names in a folder.
     *
     * <p>So {@code Tiles/Grass.png} and {@code tiles/grass.png} name the same place, as do a name written with a
     * composed {@code ü} and one written with {@code u} and a combining diaeresis.
     *
     * @param path the project path
     * @return the key
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public static String key(@NotNull final String path) {
        final String composed = Normalizer.normalize(Objects.requireNonNull(path, "path"), Normalizer.Form.NFC);
        return Normalizer.normalize(composed.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
    }

    /**
     * Splits a project path into its segments, skipping empty ones.
     *
     * @param path the project path
     * @return the segments in order
     */
    @NotNull
    private static List<String> segments(@NotNull final String path) {
        final List<String> segments = new ArrayList<>();
        for (final String segment : path.split("/", -1)) {
            if (!segment.isEmpty()) {
                segments.add(segment);
            }
        }
        return segments;
    }
}
