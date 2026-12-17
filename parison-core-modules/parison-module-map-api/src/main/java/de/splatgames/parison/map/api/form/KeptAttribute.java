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
 * An attribute of an element that the reader does not know, such as one a newer Tiled or another tool wrote, kept so
 * that it is written back where it stood.
 *
 * <p>Its place among the element's attributes is given by {@link SourceForm#order()}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name  the attribute's name, as written
 * @param value the attribute's value, unescaped
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceForm
 */
public record KeptAttribute(@NotNull String name, @NotNull String value) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if the name is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeptAttribute {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("A kept attribute has a name");
        }
    }
}
