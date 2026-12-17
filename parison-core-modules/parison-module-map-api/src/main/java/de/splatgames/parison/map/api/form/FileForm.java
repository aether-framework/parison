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

package de.splatgames.parison.map.api.form;

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * How a whole file was laid out: its line ending, its XML declaration, a byte order mark, what follows its content
 * and, for JSON, its indentation.
 *
 * <p>Tiled writes {@code \n} line endings, the declaration {@code <?xml version="1.0" encoding="UTF-8"?>}, no byte
 * order mark, a line break at the end, one space per level in XML and four in JSON. {@link #XML} and {@link #JSON} are
 * those layouts; a file read in another layout keeps it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param newline       the line ending, {@code \n} or {@code \r\n}
 * @param declaration   the XML declaration as written, if it is not Tiled's; empty for Tiled's, and for JSON
 * @param byteOrderMark whether the file starts with a UTF-8 byte order mark
 * @param finalNewline  whether the file ends with a line ending
 * @param indent        the spaces per level of nesting
 * @param epilog        what follows the root element or value, where it is more than one line break: several line
 *                      breaks, or comments and processing instructions after an XML root; written instead of the final
 *                      line break
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FileForm(@NotNull String newline,
                       @NotNull Optional<String> declaration,
                       boolean byteOrderMark,
                       boolean finalNewline,
                       int indent,
                       @NotNull Optional<String> epilog) {

    /**
     * Tiled's layout of an XML file.
     */
    @NotNull
    public static final FileForm XML = new FileForm("\n", Optional.empty(), false, true, 1, Optional.empty());

    /**
     * Tiled's layout of a JSON file, as Qt writes it.
     */
    @NotNull
    public static final FileForm JSON = new FileForm("\n", Optional.empty(), false, true, 4, Optional.empty());

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if the line ending is neither {@code \n} nor {@code \r\n}, or the indentation
     *                                  is negative or above 16
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FileForm {
        Objects.requireNonNull(newline, "newline");
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(epilog, "epilog");
        if (!"\n".equals(newline) && !"\r\n".equals(newline)) {
            throw new IllegalArgumentException("A line ending is \\n or \\r\\n");
        }
        if (indent < 0 || indent > 16) {
            throw new IllegalArgumentException("An indentation has 0 to 16 spaces, not " + indent);
        }
    }
}
