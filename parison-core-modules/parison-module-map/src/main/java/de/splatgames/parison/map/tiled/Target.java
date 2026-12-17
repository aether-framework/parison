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

package de.splatgames.parison.map.tiled;

import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The Tiled version a TMX or TSX file is written for.
 *
 * <p>{@link #CURRENT} writes each file in the format version it was read in, and a map or tileset made in Parison in
 * the form of Tiled 1.10 and later, so every file read is written back as it was. {@link #V1_9} writes the form
 * Tiled 1.9 reads, with the class of objects and tiles in a {@code class} attribute; {@link #V1_8} the form of Tiled
 * 1.8, without classes on maps, layers, tilesets and wang sets and without the tile rectangles, render sizes and fill
 * modes of 1.9.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Target {

    /**
     * The version the file was read in, or 1.10 and later for new content.
     */
    CURRENT(""),

    /**
     * Tiled 1.9.
     */
    V1_9("1.9"),

    /**
     * Tiled 1.8.
     */
    V1_8("1.8");

    /**
     * The format version written, or the empty text for the version read.
     */
    @NotNull
    private final String version;

    /**
     * Creates a target.
     *
     * @param version the format version written, or empty
     */
    Target(@NotNull final String version) {
        this.version = version;
    }

    /**
     * Returns the format version a file is written in.
     *
     * @param read the version the file was read in, if any
     * @return the version
     */
    @NotNull
    String version(@NotNull final Optional<String> read) {
        return this.version.isEmpty() ? read.orElse("1.10") : this.version;
    }

    /**
     * Returns the suffix the target's formats carry in their names.
     *
     * @return empty for {@link #CURRENT}, else {@code -1-9} or {@code -1-8}, since format names hold no dots
     */
    @NotNull
    String suffix() {
        return this.version.isEmpty() ? "" : "-" + this.version.replace('.', '-');
    }

    /**
     * Returns the name of the attribute that holds the class of objects and tiles in a format version.
     *
     * @param version the format version
     * @return {@code class} for 1.9, else {@code type}
     */
    @NotNull
    public static String classAttribute(@NotNull final String version) {
        return "1.9".equals(version) ? "class" : "type";
    }

    /**
     * Tells whether a format version writes classes on maps, layers, tilesets and wang sets.
     *
     * @param version the format version
     * @return {@code false} for 1.8 and earlier
     */
    public static boolean writesClasses(@NotNull final String version) {
        return !olderThan(version, 9);
    }

    /**
     * Tells whether a format version is older than 1.minor.
     *
     * @param version the format version, such as {@code 1.10}
     * @param minor   the minor version of Tiled 1 to compare with
     * @return {@code true} if the version is 1.x with x below {@code minor}, or below 1
     */
    static boolean olderThan(@NotNull final String version, final int minor) {
        final String[] parts = version.split("\\.", -1);
        try {
            final int major = Integer.parseInt(parts[0]);
            final int found = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            return major < 1 || (major == 1 && found < minor);
        } catch (final NumberFormatException exception) {
            return false;
        }
    }
}
