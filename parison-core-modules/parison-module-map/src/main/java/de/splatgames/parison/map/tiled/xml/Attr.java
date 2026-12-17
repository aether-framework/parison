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

package de.splatgames.parison.map.tiled.xml;

import de.splatgames.parison.map.tiled.TiledNumbers;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * One attribute as Tiled writes it for a value: its name, its text, and whether Tiled leaves it out.
 *
 * <p>The writers list an element's attributes in Tiled's order, each with the text Tiled would write. The same list
 * tells a reader which attributes of a file differ from Tiled's way, so writing and the record of the difference can
 * never disagree.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name the attribute's name
 * @param text the text Tiled writes
 * @param omit whether Tiled leaves the attribute out, because the value is its default
 * @author Erik Pförtner
 * @since 0.1.0
 */
record Attr(@NotNull String name, @NotNull String text, boolean omit) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    Attr {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
    }

    /**
     * Collects the attributes of one element in order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Builder {

        /**
         * The attributes so far.
         */
        @NotNull
        private final List<Attr> attrs = new ArrayList<>();

        /**
         * Starts an empty list.
         */
        Builder() {
            // Empty.
        }

        /**
         * Adds an attribute that is always written.
         *
         * @param name the name
         * @param text the text
         * @return this list
         */
        @NotNull
        Builder always(@NotNull final String name, @NotNull final String text) {
            this.attrs.add(new Attr(name, text, false));
            return this;
        }

        /**
         * Adds an attribute that is written unless a condition says it holds its default.
         *
         * @param name     the name
         * @param text     the text
         * @param isDefault whether the value is the default Tiled leaves out
         * @return this list
         */
        @NotNull
        Builder unless(@NotNull final String name, @NotNull final String text, final boolean isDefault) {
            this.attrs.add(new Attr(name, text, isDefault));
            return this;
        }

        /**
         * Adds a text attribute that is written unless it is empty.
         *
         * @param name the name
         * @param text the text
         * @return this list
         */
        @NotNull
        Builder text(@NotNull final String name, @NotNull final String text) {
            return this.unless(name, text, text.isEmpty());
        }

        /**
         * Adds an optional text attribute, written only when present.
         *
         * @param name the name
         * @param text the text, or empty
         * @return this list
         */
        @NotNull
        Builder optional(@NotNull final String name, @NotNull final Optional<String> text) {
            return this.unless(name, text.orElse(""), text.isEmpty());
        }

        /**
         * Adds a number attribute written unless it equals a default.
         *
         * @param name     the name
         * @param value    the number
         * @param fallback the default
         * @return this list
         */
        @NotNull
        Builder number(@NotNull final String name, final double value, final double fallback) {
            return this.unless(name, TiledNumbers.format(value), Double.compare(value, fallback) == 0);
        }

        /**
         * Adds a whole number attribute written unless it equals a default.
         *
         * @param name     the name
         * @param value    the number
         * @param fallback the default
         * @return this list
         */
        @NotNull
        Builder integer(@NotNull final String name, final long value, final long fallback) {
            return this.unless(name, Long.toString(value), value == fallback);
        }

        /**
         * Adds a flag attribute, {@code 1} or {@code 0}, written unless it equals a default.
         *
         * @param name     the name
         * @param value    the flag
         * @param fallback the default
         * @return this list
         */
        @NotNull
        Builder flag(@NotNull final String name, final boolean value, final boolean fallback) {
            return this.unless(name, value ? "1" : "0", value == fallback);
        }

        /**
         * Returns the attributes.
         *
         * @return the list, in the order added
         */
        @NotNull
        List<Attr> build() {
            return List.copyOf(this.attrs);
        }
    }
}
