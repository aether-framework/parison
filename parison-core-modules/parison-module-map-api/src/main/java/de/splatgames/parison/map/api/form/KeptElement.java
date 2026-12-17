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
import org.jetbrains.annotations.NotNull;

/**
 * A child element the reader does not know, or a comment, kept as the XML text it was so that it is written back where
 * it stood.
 *
 * <p>The index counts the children of the parent element as they are written, known and kept ones alike, from 0: a
 * kept element with index 2 is written as the third child, after the first two the parent writes. An index beyond the
 * children the parent writes places the element last. The text keeps the element's own white space and line breaks
 * as {@code \n}; the writer turns them into the file's line ending.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param index the place among the parent's children, from 0
 * @param xml   the element or comment as XML text, from {@code <} to its last {@code >}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceForm
 */
public record KeptElement(int index, @NotNull String xml) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code xml} is {@code null}
     * @throws IllegalArgumentException if the index is negative or the text does not start with {@code <}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeptElement {
        Objects.requireNonNull(xml, "xml");
        if (index < 0) {
            throw new IllegalArgumentException("A kept element's index is at least 0, not " + index);
        }
        if (!xml.startsWith("<")) {
            throw new IllegalArgumentException("A kept element is XML text that starts with <");
        }
    }
}
