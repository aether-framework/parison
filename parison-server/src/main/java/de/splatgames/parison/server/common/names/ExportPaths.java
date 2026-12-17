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

package de.splatgames.parison.server.common.names;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Turns the names of folders and documents into the paths an export writes, and checks the limits on them.
 *
 * <h2>Escaping</h2>
 *
 * <p>{@link #segment(String)} makes one name safe on every common file system, as a pure function of the name, so
 * the same tree always exports to the same paths: the characters {@code < > : " | ? *} become {@code _}; dots and
 * spaces at the end are dropped; a reserved Windows device name ({@code CON}, {@code PRN}, {@code AUX}, {@code NUL},
 * {@code COM1} to {@code COM9}, {@code LPT1} to {@code LPT9}, in any case, also before an extension such as
 * {@code nul.txt}) gets {@code _} after it. Valid names (see {@link EntryNames}) never contain separators or control
 * characters, so nothing else changes; Unicode stays as it is. Two different names can escape to the same segment
 * ({@code A?} and {@code A_}); the export decides how to keep both.
 *
 * <h2>Limits</h2>
 *
 * <p>An exported path must work where Windows' classic limit of 260 characters still applies, with room for the
 * folder an archive is extracted into. A project therefore keeps, unless it lifts the limits, at most
 * {@value #MAX_DEPTH} levels of folders and at most {@value #MAX_LENGTH} characters per path. The length counts the
 * escaped segments of the folders and of the document's name, joined by {@code /}: the path a document's files are
 * written under. A format adds its file extension or its own file names below that.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EntryNames
 */
public final class ExportPaths {

    /**
     * The deepest a folder may be nested: a folder at the top of a project has depth 1.
     */
    public static final int MAX_DEPTH = 12;

    /**
     * The most characters an exported path may have, counted in UTF-16 code units as Windows counts them.
     */
    public static final int MAX_LENGTH = 200;

    /**
     * The device names Windows reserves, in upper case.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> RESERVED = Set.of("CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4",
            "COM5", "COM6", "COM7", "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8",
            "LPT9");

    /**
     * The characters Windows cannot store in a name.
     */
    @NotNull
    private static final String UNSAFE = "<>:\"|?*";

    /**
     * Prevents instantiation; the class only holds the rules.
     */
    private ExportPaths() {
    }

    /**
     * Returns the path segment a name is exported as.
     *
     * @param name the name of a folder or document
     * @return the escaped segment, never empty: {@code _} if nothing of the name remains
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static String segment(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final StringBuilder escaped = new StringBuilder(name.length() + 1);
        for (int index = 0; index < name.length(); index++) {
            final char character = name.charAt(index);
            escaped.append(UNSAFE.indexOf(character) >= 0 || character < ' ' || character == '/' || character == '\\'
                    ? '_' : character);
        }
        int end = escaped.length();
        while (end > 0 && (escaped.charAt(end - 1) == '.' || escaped.charAt(end - 1) == ' ')) {
            end--;
        }
        escaped.setLength(end);
        if (escaped.isEmpty()) {
            return "_";
        }
        final int dot = escaped.indexOf(".");
        final String stem = dot < 0 ? escaped.toString() : escaped.substring(0, dot);
        if (RESERVED.contains(stem.stripTrailing().toUpperCase(Locale.ROOT))) {
            escaped.insert(stem.length(), '_');
        }
        return escaped.toString();
    }

    /**
     * Returns the exported path of an entry from its names.
     *
     * @param names the names from the top of the project down to the entry itself
     * @return the escaped segments joined by {@code /}; empty for no names
     * @throws NullPointerException if {@code names} or one of them is {@code null}
     */
    @NotNull
    public static String path(@NotNull final List<String> names) {
        final StringBuilder path = new StringBuilder();
        for (final String name : Objects.requireNonNull(names, "names")) {
            if (!path.isEmpty()) {
                path.append('/');
            }
            path.append(segment(name));
        }
        return path.toString();
    }

    /**
     * Tells whether an entry breaks a limit, and which, in English.
     *
     * @param names    the names from the top of the project down to the entry itself
     * @param isFolder whether the entry is a folder; only folders count toward the depth
     * @return the reason in words, such as {@code "is nested 13 folders deep; the limit is 12"}, or {@code null} if
     *         the entry keeps both limits
     * @throws NullPointerException if {@code names} or one of them is {@code null}
     * @see #check(List, boolean)
     */
    @Nullable
    public static String problem(@NotNull final List<String> names, final boolean isFolder) {
        final PathProblem problem = check(names, isFolder);
        return problem == null ? null : problem.sentence();
    }

    /**
     * Tells whether an entry breaks a limit, which, and by how much.
     *
     * <p>The depth is checked first: an entry that breaks both limits reports {@code too-deep}.
     *
     * @param names    the names from the top of the project down to the entry itself
     * @param isFolder whether the entry is a folder; only folders count toward the depth
     * @return the problem, or {@code null} if the entry keeps both limits
     * @throws NullPointerException if {@code names} or one of them is {@code null}
     */
    @Nullable
    public static PathProblem check(@NotNull final List<String> names, final boolean isFolder) {
        final int depth = isFolder ? names.size() : names.size() - 1;
        if (depth > MAX_DEPTH) {
            return new PathProblem(PathProblem.TOO_DEEP, depth, MAX_DEPTH);
        }
        final int length = path(names).length();
        if (length > MAX_LENGTH) {
            return new PathProblem(PathProblem.TOO_LONG, length, MAX_LENGTH);
        }
        return null;
    }
}
