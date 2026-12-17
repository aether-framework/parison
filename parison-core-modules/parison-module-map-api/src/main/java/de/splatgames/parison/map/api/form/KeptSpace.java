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
 * The white space a file wrote before one child of an element, or before the element's end tag, where Tiled writes
 * other white space.
 *
 * <p>Tiled starts every child on a new line, indented by one space per level, and its end tag the same way after
 * children. The index counts the children as {@link KeptElement#index()} does; the index one past the last child
 * stands for the end tag. Line breaks are kept as {@code \n}; the writer turns them into the file's line ending.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param index the child before which the space stood, or the number of children for the end tag
 * @param text  the white space, possibly empty
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceForm
 */
public record KeptSpace(int index, @NotNull String text) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if the index is negative or the text holds more than white space
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeptSpace {
        Objects.requireNonNull(text, "text");
        if (index < 0) {
            throw new IllegalArgumentException("A kept space's index is at least 0, not " + index);
        }
        if (!text.isBlank()) {
            throw new IllegalArgumentException("A kept space holds white space only");
        }
    }
}
