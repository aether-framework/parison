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

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How one JSON object of a world or project file was written, where that differs from how Tiled writes it.
 *
 * <p>Tiled writes the members of an object sorted by name, as Qt keeps them, and numbers in their shortest form. A file
 * written by another tool may have another order or other number texts; the form keeps both. A member it does not
 * name is written after those it names, in name order.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param order the member names in the order the file wrote them; empty for Tiled's order
 * @param texts the texts of numbers Tiled writes differently
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KeptText
 */
public record JsonForm(@NotNull @Unmodifiable List<String> order, @NotNull @Unmodifiable List<KeptText> texts) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public JsonForm {
        order = List.copyOf(order);
        texts = List.copyOf(texts);
    }

    /**
     * Returns a form if it says anything, for a record's optional form.
     *
     * @param order the member order
     * @param texts the kept number texts
     * @return the form, or empty if both lists are empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Optional<JsonForm> of(@NotNull final List<String> order, @NotNull final List<KeptText> texts) {
        return order.isEmpty() && texts.isEmpty() ? Optional.empty() : Optional.of(new JsonForm(order, texts));
    }

    /**
     * Returns the kept text of one member.
     *
     * @param name the member's name
     * @return the kept text, or empty if the file wrote the number as Tiled does
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<KeptText> text(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final KeptText text : this.texts) {
            if (text.name().equals(name)) {
                return Optional.of(text);
            }
        }
        return Optional.empty();
    }
}
