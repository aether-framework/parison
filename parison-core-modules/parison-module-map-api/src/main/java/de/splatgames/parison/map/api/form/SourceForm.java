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
 * How one element of a file was written, where that differs from how Tiled writes it.
 *
 * <p>Every record of the map model that stands for an element carries an optional form. Reading a file fills it with
 * exactly what the typed record cannot say: the order of the attributes when it is not Tiled's, the text of values
 * Tiled would write differently, attributes and child elements the reader does not know, and white space. Writing
 * uses it to give the same bytes; a value that changed is written in Tiled's form, and an attribute that is new is
 * written after those the order names. A record without a form is written exactly as Tiled writes it.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #order()} lists the names of every attribute of the element in the order the file wrote them, known
 *       and kept ones; it is empty when the order is Tiled's and no attribute is kept. A known attribute it names is
 *       written even when it holds its default, because the file wrote it; one it does not name is written only when
 *       it differs from its default, after the named ones.</li>
 *   <li>{@link #texts()} holds at most one entry per name; see {@link KeptText}. An entry for an attribute that
 *       {@link #order()} does not name, with an empty written text, says the file left out an attribute Tiled writes;
 *       it stays out while its value still has the entry's canonical text.</li>
 *   <li>{@link #attributes()} are written at their place in {@link #order()}; {@link #elements()} and
 *       {@link #spaces()} at their index among the children.</li>
 *   <li>{@link #propertiesAt()} gives the index among the children at which the file wrote the element's
 *       {@code <properties>}, where Tiled writes them before its other content; empty for Tiled's place.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param order      the attribute names in the order the file wrote them; empty for Tiled's order
 * @param texts      the texts of values that Tiled writes differently
 * @param attributes the attributes the reader does not know
 * @param elements   the child elements and comments the reader does not know
 * @param spaces     the white space where Tiled writes other white space
 * @param propertiesAt the index of the {@code <properties>} child, where it is not Tiled's
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KeptText
 * @see KeptAttribute
 * @see KeptElement
 * @see KeptSpace
 */
public record SourceForm(@NotNull @Unmodifiable List<String> order,
                         @NotNull @Unmodifiable List<KeptText> texts,
                         @NotNull @Unmodifiable List<KeptAttribute> attributes,
                         @NotNull @Unmodifiable List<KeptElement> elements,
                         @NotNull @Unmodifiable List<KeptSpace> spaces,
                         @NotNull Optional<Integer> propertiesAt) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SourceForm {
        order = List.copyOf(order);
        texts = List.copyOf(texts);
        attributes = List.copyOf(attributes);
        elements = List.copyOf(elements);
        spaces = List.copyOf(spaces);
        Objects.requireNonNull(propertiesAt, "propertiesAt");
        if (propertiesAt.isPresent() && propertiesAt.get() < 0) {
            throw new IllegalArgumentException("The index of the properties is at least 0");
        }
    }

    /**
     * Returns a form if it says anything, for a record's optional form.
     *
     * @param order      the attribute order
     * @param texts      the kept texts
     * @param attributes the kept attributes
     * @param elements   the kept elements
     * @param spaces     the kept white space
     * @param propertiesAt the index of the properties, where it is not Tiled's
     * @return the form, or empty if it says nothing
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Optional<SourceForm> of(@NotNull final List<String> order,
                                          @NotNull final List<KeptText> texts,
                                          @NotNull final List<KeptAttribute> attributes,
                                          @NotNull final List<KeptElement> elements,
                                          @NotNull final List<KeptSpace> spaces,
                                          @NotNull final Optional<Integer> propertiesAt) {
        final SourceForm form = new SourceForm(order, texts, attributes, elements, spaces, propertiesAt);
        return form.isEmpty() ? Optional.empty() : Optional.of(form);
    }

    /**
     * Tells whether the form says nothing beyond Tiled's own way of writing.
     *
     * @return {@code true} if every list is empty and the properties are at Tiled's place
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.order.isEmpty() && this.texts.isEmpty() && this.attributes.isEmpty() && this.elements.isEmpty()
                && this.spaces.isEmpty() && this.propertiesAt.isEmpty();
    }

    /**
     * Returns the kept text of one attribute or member.
     *
     * @param name the attribute's or member's name
     * @return the kept text, or empty if the file wrote the value as Tiled does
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
