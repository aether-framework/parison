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

package de.splatgames.parison.translation.api.owned;

import de.splatgames.parison.translation.api.StringRef;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What Translation's action {@link OwnedText#ACTION} answers: the rows of the request's slots after the request.
 *
 * <p>The owner module keeps each row's {@link OwnedString#string()} in its document; the reference stays valid for the
 * life of the row.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param strings the rows, in the order of the request's slots; for a retiring or a restoring every row of the
 *                document
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OwnedText
 */
public record OwnedTextResult(@NotNull List<OwnedString> strings) {

    /**
     * Copies the rows.
     *
     * @throws NullPointerException if {@code strings} is or contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OwnedTextResult {
        strings = List.copyOf(Objects.requireNonNull(strings, "strings"));
    }

    /**
     * Returns the row of a slot.
     *
     * @param slot the slot
     * @return the row, or empty if the answer has none for the slot
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    @NotNull
    public Optional<OwnedString> string(@NotNull final String slot) {
        Objects.requireNonNull(slot, "slot");
        return this.strings.stream().filter(string -> string.slot().equals(slot)).findFirst();
    }

    /**
     * One row an owner module owns.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param slot    the slot of the owner document
     * @param table   the id of the table that holds the row
     * @param entry   the id of the row
     * @param key     the row's key, which games look the text up by
     * @param text    the row's source text; empty when it has none
     * @param aside   why the row is set aside, as it was when the request was answered, each reason once; empty while
     *                it is in use. The document may say otherwise once the change is stored, see {@link TextOwner}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OwnedString(@NotNull String slot,
                              @NotNull String table,
                              @NotNull String entry,
                              @NotNull String key,
                              @NotNull String text,
                              @NotNull @Unmodifiable List<AsideReason> aside) {

        /**
         * Checks the components and copies the reasons.
         *
         * @throws NullPointerException     if a component is {@code null}
         * @throws IllegalArgumentException if {@code table} or {@code entry} is not an id
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OwnedString {
            Objects.requireNonNull(slot, "slot");
            StringRef.of(Objects.requireNonNull(table, "table"), Objects.requireNonNull(entry, "entry"));
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(text, "text");
            aside = List.copyOf(Objects.requireNonNull(aside, "aside"));
        }

        /**
         * Creates an owned row from its reference.
         *
         * @param slot    the slot of the owner document
         * @param string  the row
         * @param key     the row's key
         * @param text    the row's source text; empty when it has none
         * @param aside   why the row is set aside; empty while it is in use
         * @throws NullPointerException if an argument is {@code null}
         */
        public OwnedString(@NotNull final String slot, @NotNull final StringRef string, @NotNull final String key,
                           @NotNull final String text, @NotNull final Set<AsideReason> aside) {
            this(slot, string.table().id(), string.entry(), key, text, aside.stream().sorted().toList());
        }

        /**
         * Tells whether the row is set aside, for whatever reason.
         *
         * @return {@code true} if it has a reason
         */
        @Contract(pure = true)
        public boolean retired() {
            return !this.aside.isEmpty();
        }

        /**
         * Returns the row, the reference the owner module keeps in its document.
         *
         * @return the row
         */
        @NotNull
        public StringRef string() {
            return StringRef.of(this.table, this.entry);
        }
    }
}
