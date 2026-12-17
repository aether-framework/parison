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

package de.splatgames.parison.module.api.parts;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The content of a document stored in parts, split into its head and its named parts.
 *
 * <p>A module's {@link DocumentParts} turns the document's value into this form and back. The head holds everything
 * that is not in a part; each part holds the value of its {@linkplain PartKind kind} under its {@link PartKey}. The
 * parts are kept sorted by key.
 * {@snippet lang=java id=partedContent :
 * final PartedContent<BoardHead> content = PartedContent.builder(new BoardHead("Harbor"))
 *         .part(BoardParts.TILES, BoardParts.TILES.key("0,0"), new Tiles(List.of(1, 1, 2)))
 *         .part(BoardParts.TILES, BoardParts.TILES.key("1,0"), new Tiles(List.of(3)))
 *         .build();
 * }
 *
 * <h2>Equality and thread safety</h2>
 * Two contents are equal when their heads and parts are equal. Instances are immutable and thread-safe as far as the
 * head and part values are; builders are confined to one thread.
 *
 * @param <H> the Java type of the head
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentParts
 */
public final class PartedContent<H> {

    /**
     * The head.
     */
    @NotNull
    private final H head;

    /**
     * The parts by key, sorted.
     */
    @NotNull
    @Unmodifiable
    private final SortedMap<PartKey, Part<?>> parts;

    /**
     * Creates the content.
     *
     * @param head  the head
     * @param parts the parts by key, sorted; taken over, not copied
     */
    private PartedContent(@NotNull final H head, @NotNull final SortedMap<PartKey, Part<?>> parts) {
        this.head = head;
        this.parts = Collections.unmodifiableSortedMap(parts);
    }

    /**
     * Starts content with a head and no parts.
     *
     * @param <H>  the Java type of the head
     * @param head the head
     * @return a builder
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <H> Builder<H> builder(@NotNull final H head) {
        return new Builder<>(Objects.requireNonNull(head, "head"));
    }

    /**
     * Returns the head.
     *
     * @return the head
     */
    @NotNull
    @Contract(pure = true)
    public H head() {
        return this.head;
    }

    /**
     * Returns the number of parts.
     *
     * @return the number of parts, zero or more
     */
    @Contract(pure = true)
    public int size() {
        return this.parts.size();
    }

    /**
     * Returns the keys of every part, sorted.
     *
     * @return the keys
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public SortedSet<PartKey> keys() {
        return Collections.unmodifiableSortedSet(new TreeSet<>(this.parts.keySet()));
    }

    /**
     * Returns the value of one part.
     *
     * @param <P>  the Java type of the kind's content
     * @param kind the kind of the part
     * @param key  the key of the part
     * @return the value, or empty if there is no such part
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the key does not start with the kind's name, or a part under the key has
     *                                  another kind
     */
    @NotNull
    public <P> Optional<P> part(@NotNull final PartKind<P> kind, @NotNull final PartKey key) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(key, "key");
        requireKind(kind, key);
        final Part<?> part = this.parts.get(key);
        if (part == null) {
            return Optional.empty();
        }
        if (!part.kind().equals(kind)) {
            throw new IllegalArgumentException("The part " + key + " is of kind " + part.kind() + ", not " + kind);
        }
        return Optional.of(kind.valueType().cast(part.value()));
    }

    /**
     * Returns every part of one kind.
     *
     * @param <P>  the Java type of the kind's content
     * @param kind the kind
     * @return the values by key, sorted; empty if the content has no part of the kind
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public <P> SortedMap<PartKey, P> parts(@NotNull final PartKind<P> kind) {
        Objects.requireNonNull(kind, "kind");
        final SortedMap<PartKey, P> values = new TreeMap<>();
        for (final Map.Entry<PartKey, Part<?>> entry : this.parts.entrySet()) {
            if (entry.getValue().kind().equals(kind)) {
                values.put(entry.getKey(), kind.valueType().cast(entry.getValue().value()));
            }
        }
        return Collections.unmodifiableSortedMap(values);
    }

    /**
     * Returns the kind of the part under a key.
     *
     * @param key the key
     * @return the kind, or empty if there is no part under the key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public Optional<PartKind<?>> kindOf(@NotNull final PartKey key) {
        final Part<?> part = this.parts.get(Objects.requireNonNull(key, "key"));
        return part == null ? Optional.empty() : Optional.of(part.kind());
    }

    /**
     * Returns the value of the part under a key, of whatever kind.
     *
     * @param key the key
     * @return the value, or empty if there is no part under the key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public Optional<Object> value(@NotNull final PartKey key) {
        final Part<?> part = this.parts.get(Objects.requireNonNull(key, "key"));
        return part == null ? Optional.empty() : Optional.of(part.value());
    }

    /**
     * Compares the head and the parts.
     *
     * @param other the other object
     * @return {@code true} if {@code other} is content with an equal head and equal parts under the same keys
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof PartedContent<?> content && this.head.equals(content.head)
                && this.parts.equals(content.parts);
    }

    /**
     * Returns a hash code of the head and the parts.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.head, this.parts);
    }

    /**
     * Returns the head and the number of parts, never the parts themselves, which can be many.
     *
     * @return for example {@code PartedContent[head=BoardHead[title=Harbor], parts=2]}
     */
    @NotNull
    @Override
    public String toString() {
        return "PartedContent[head=" + this.head + ", parts=" + this.parts.size() + "]";
    }

    /**
     * Checks that a key belongs to a kind.
     *
     * @param kind the kind
     * @param key  the key
     * @throws IllegalArgumentException if the key's first segment is not the kind's name
     */
    private static void requireKind(@NotNull final PartKind<?> kind, @NotNull final PartKey key) {
        if (!key.kind().equals(kind.name())) {
            throw new IllegalArgumentException("The key " + key + " does not belong to the part kind " + kind.name()
                    + "; its first segment must be \"" + kind.name() + "\"");
        }
    }

    /**
     * One part: its kind and its value.
     *
     * @param <P>   the Java type of the kind's content
     * @param kind  the kind
     * @param value the value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Part<P>(@NotNull PartKind<P> kind, @NotNull P value) {
    }

    /**
     * Collects the parts of a {@link PartedContent}.
     *
     * <p>A builder is confined to one thread and may be built more than once; each build copies what was added.
     *
     * @param <H> the Java type of the head
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder<H> {

        /**
         * The head.
         */
        @NotNull
        private final H head;

        /**
         * The parts added so far.
         */
        @NotNull
        private final SortedMap<PartKey, Part<?>> parts = new TreeMap<>();

        /**
         * Creates a builder.
         *
         * @param head the head
         */
        private Builder(@NotNull final H head) {
            this.head = head;
        }

        /**
         * Adds a part.
         *
         * @param <P>   the Java type of the kind's content
         * @param kind  the kind of the part
         * @param key   the key, starting with the kind's name
         * @param value the value
         * @return this builder
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if the key does not start with the kind's name, or a part with the key was
         *                                  added already
         */
        @NotNull
        @Contract("_, _, _ -> this")
        public <P> Builder<H> part(@NotNull final PartKind<P> kind,
                                   @NotNull final PartKey key,
                                   @NotNull final P value) {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
            requireKind(kind, key);
            if (this.parts.containsKey(key)) {
                throw new IllegalArgumentException("The part " + key + " was added already; each key names one part");
            }
            this.parts.put(key, new Part<>(kind, kind.valueType().cast(value)));
            return this;
        }

        /**
         * Builds the content.
         *
         * @return the content with the head and every part added so far
         */
        @NotNull
        @Contract("-> new")
        public PartedContent<H> build() {
            return new PartedContent<>(this.head, new TreeMap<>(this.parts));
        }
    }
}
