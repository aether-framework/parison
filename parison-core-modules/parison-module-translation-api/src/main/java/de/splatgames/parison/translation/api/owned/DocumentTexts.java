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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The texts a document has, in the order translators read them.
 *
 * <p>A module whose documents have texts writes one function that lists them and contributes it as a {@link TextOwner}:
 * {@snippet lang=java id=textsOfADocument :
 * @NotNull
 * static DocumentTexts of(@NotNull final Letter letter) {
 *     final DocumentTexts.Builder texts = DocumentTexts.builder();
 *     for (final Letter.Paragraph paragraph : letter.paragraphs()) {
 *         texts.slot(OwnedSlot.of("paragraph." + paragraph.id()).context(paragraph.hint()));
 *     }
 *     return texts.build();
 * }
 * }
 *
 * <p>Three things can be said about a text. A {@linkplain Builder#slot slot} that is listed is in use. One that is not
 * listed is gone, and its row is set aside. One that begins with a {@linkplain Builder#keep kept prefix} cannot be
 * judged now, because what it belongs to cannot be read: its row stays exactly as it is. Never leave out what you
 * cannot read, since a translation somebody wrote would disappear from the game; {@link Builder#within} does it right
 * by itself.
 *
 * <p>Instances are immutable and thread-safe, and equal when they list the same in the same order.
 *
 * @param items the texts and the kept prefixes, in reading order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DocumentTexts(@NotNull @Unmodifiable List<Item> items) {

    /**
     * Writes what went wrong in a part of a document that is kept for that reason.
     */
    private static final System.Logger LOG = System.getLogger(DocumentTexts.class.getName());

    /**
     * Copies the items.
     *
     * @throws NullPointerException     if {@code items} is or contains {@code null}
     * @throws IllegalArgumentException if a slot is listed twice
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentTexts {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        final Set<String> names = new HashSet<>();
        for (final Item item : items) {
            if (item instanceof final OwnedSlot slot && !names.add(slot.name())) {
                throw new IllegalArgumentException("The slot " + slot.name() + " is listed twice");
            }
        }
    }

    /**
     * Returns a builder without texts.
     *
     * @return the builder
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the slots in reading order, without the kept prefixes.
     *
     * @return the slots
     */
    @NotNull
    @Unmodifiable
    public List<OwnedSlot> slots() {
        return this.items.stream().filter(OwnedSlot.class::isInstance).map(OwnedSlot.class::cast).toList();
    }

    /**
     * Tells what the document says about a text.
     *
     * <p>An action that writes a text may ask this of the document as it is stored, to tell the person that the line
     * is not there any more.
     *
     * @param slot the slot
     * @return {@code true} if the document has the text or cannot be judged about it, {@code false} if it has no such
     *         text
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    public boolean mayHold(@NotNull final String slot) {
        Objects.requireNonNull(slot, "slot");
        return this.items.stream().anyMatch(item -> switch (item) {
            case final OwnedSlot held -> held.name().equals(slot);
            case final Kept kept -> slot.startsWith(kept.prefix());
        });
    }

    /**
     * What a document says about one text or about some it cannot judge.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Item permits OwnedSlot, Kept {
    }

    /**
     * The texts that begin with a prefix cannot be judged now.
     *
     * @param prefix the start of their slots, such as {@code step.<id>.}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Kept(@NotNull String prefix) implements Item {

        /**
         * Checks the prefix.
         *
         * @throws NullPointerException if {@code prefix} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Kept {
            Objects.requireNonNull(prefix, "prefix");
        }
    }

    /**
     * Collects the texts of a document in reading order.
     *
     * <p>Not thread-safe; each call of a {@link TextOwner} uses its own.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * What was said so far.
         */
        @NotNull
        private final List<Item> items = new ArrayList<>();

        /**
         * Creates a builder without texts.
         */
        private Builder() {
        }

        /**
         * Adds a text the document has.
         *
         * @param slot the slot
         * @return this builder
         * @throws NullPointerException if {@code slot} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder slot(@NotNull final OwnedSlot slot) {
            this.items.add(Objects.requireNonNull(slot, "slot"));
            return this;
        }

        /**
         * Says that the texts beginning with a prefix cannot be judged now, for example because the add-on that knows
         * the step is not installed. Their rows stay as they are.
         *
         * @param prefix the start of their slots, with its last dot
         * @return this builder
         * @throws NullPointerException if {@code prefix} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder keep(@NotNull final String prefix) {
            this.items.add(new Kept(prefix));
            return this;
        }

        /**
         * Adds the texts of one element of the document, and keeps them all if that fails.
         *
         * <p>Use it for every element whose texts another module names, and whenever one broken element must not hold
         * up the others. A failure is written to the log. Call the other module's extension directly, not through
         * {@link de.splatgames.parison.module.api.extension.Contributed#call}, which would report the whole document
         * as unreadable.
         *
         * @param prefix the start of the slots of the element, with its last dot
         * @param texts  adds the element's texts, all of which begin with {@code prefix}
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder within(@NotNull final String prefix, @NotNull final Consumer<? super Builder> texts) {
            Objects.requireNonNull(prefix, "prefix");
            Objects.requireNonNull(texts, "texts");
            final Builder own = new Builder();
            try {
                texts.accept(own);
                for (final OwnedSlot slot : new DocumentTexts(own.items).slots()) {
                    if (!slot.name().startsWith(prefix)) {
                        throw new IllegalArgumentException("The slot " + slot.name() + " does not begin with "
                                + prefix);
                    }
                }
            } catch (final RuntimeException | LinkageError failure) {
                LOG.log(System.Logger.Level.WARNING, "The texts of " + prefix + " cannot be named; they are kept as "
                        + "they are", failure);
                return this.keep(prefix);
            }
            this.items.addAll(own.items);
            return this;
        }

        /**
         * Returns the texts.
         *
         * @return the texts
         * @throws IllegalArgumentException if a slot was added twice
         */
        @NotNull
        @Contract("-> new")
        public DocumentTexts build() {
            return new DocumentTexts(this.items);
        }
    }
}
