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

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads a file with a format and writes it again, and describes where the bytes differ.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RoundTrip {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private RoundTrip() {
    }

    /**
     * Reads and writes one file.
     *
     * @param <T>     the content type
     * @param format  the format
     * @param initial the content of a new document
     * @param bytes   the file
     * @param context the context both directions use
     * @return {@code null} if the file comes back byte for byte, else a description of the first difference
     */
    @Nullable
    static <T> String check(@NotNull final DocumentFormat<T> format,
                            @NotNull final T initial,
                            @NotNull final byte[] bytes,
                            @NotNull final FormatContext context) {
        final String path = format.shape().path().orElseThrow();
        final DataResult<T> read = format.readNew(FileSet.builder().add(path, bytes).build(), initial, context);
        if (read.isError()) {
            return "cannot be read: " + read.error().orElse("");
        }
        final byte[] written = format.write(read.result().orElseThrow(), context).bytes(path);
        if (written == null) {
            return "writes no " + path;
        }
        return difference(bytes, written);
    }

    /**
     * Describes the first difference of two files.
     *
     * @param expected the original
     * @param actual   the file written
     * @return {@code null} if they are equal, else the place and the text around it in both
     */
    @Nullable
    static String difference(@NotNull final byte[] expected, @NotNull final byte[] actual) {
        final int length = Math.min(expected.length, actual.length);
        int index = 0;
        while (index < length && expected[index] == actual[index]) {
            index++;
        }
        if (index == expected.length && index == actual.length) {
            return null;
        }
        final int from = Math.max(0, index - 60);
        return "differs at byte " + index + " of " + expected.length + " (written " + actual.length + ")\n  expected: "
                + excerpt(expected, from) + "\n  written:  " + excerpt(actual, from);
    }

    /**
     * Returns a short excerpt of a file.
     *
     * @param bytes the file
     * @param from  where the excerpt starts
     * @return about 160 bytes as text, with line breaks shown
     */
    @NotNull
    private static String excerpt(@NotNull final byte[] bytes, final int from) {
        final int to = Math.min(bytes.length, from + 160);
        return new String(bytes, from, Math.max(0, to - from), StandardCharsets.UTF_8).replace("\r", "\\r")
                .replace("\n", "\\n");
    }
}
