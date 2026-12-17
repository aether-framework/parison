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

import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import java.lang.reflect.Modifier;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One kind of part of a document stored in parts, such as the chunks of a grid or the buckets of an object layer,
 * with the Java type and the codec of its content.
 *
 * <p>A module declares each kind once as a constant and adds it to its {@link DocumentParts}. Every part whose
 * {@linkplain PartKey#kind() key starts with} the kind's name is encoded and decoded with the kind's codec, and is
 * migrated with the data fixes registered under the kind's {@linkplain #typeReference(DocumentType) type reference}.
 *
 * <h2>Names</h2>
 * A kind name starts with a lower-case ASCII letter and continues with lower-case letters, digits and single inner
 * hyphens, at most {@value #MAX_NAME_LENGTH} characters, for example {@code grid} or {@code objects}. Like a document
 * type's name, a published kind name never changes: it is part of every stored key.
 *
 * <h2>Equality and thread safety</h2>
 * Two kinds are equal when their names and value types are equal; the codec is not compared. Instances are immutable
 * and thread-safe as far as the codec is.
 *
 * @param <P> the Java type of a part's content
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentParts#withKind(PartKind)
 */
public final class PartKind<P> {

    /**
     * The maximum number of characters of a kind name.
     */
    public static final int MAX_NAME_LENGTH = 32;

    /**
     * The kind's name, the first segment of its keys.
     */
    @NotNull
    private final String name;

    /**
     * The Java type of a part's content.
     */
    @NotNull
    private final Class<P> valueType;

    /**
     * Encodes and decodes a part's content in the current data version.
     */
    @NotNull
    private final Codec<P> codec;

    /**
     * Creates a kind.
     *
     * @param name      the kind's name
     * @param valueType the Java type of a part's content
     * @param codec     the codec of a part's content
     */
    private PartKind(@NotNull final String name, @NotNull final Class<P> valueType, @NotNull final Codec<P> codec) {
        this.name = name;
        this.valueType = valueType;
        this.codec = codec;
    }

    /**
     * Returns a kind whose codec is derived from its value type, a public record.
     *
     * <p>The codec is derived with {@link RecordCodecs#derive(Class)}, with the rules described there.
     *
     * @param <P>       the Java type of a part's content
     * @param name      the kind's name
     * @param valueType the Java type of a part's content, a public record
     * @return the kind
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the name breaks the rules described on {@link PartKind}, the value type is
     *                                  not a public record, or no codec can be derived from it
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <P> PartKind<P> of(@NotNull final String name, @NotNull final Class<P> valueType) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(valueType, "valueType");
        if (!valueType.isRecord() || !Modifier.isPublic(valueType.getModifiers())) {
            throw new IllegalArgumentException("Part kind \"" + name + "\": " + valueType.getName() + " is not a "
                    + "public record a codec could be derived from; pass a codec with PartKind.of(name, type, codec)");
        }
        return of(name, valueType, derive(valueType));
    }

    /**
     * Returns a kind with a declared codec.
     *
     * @param <P>       the Java type of a part's content
     * @param name      the kind's name
     * @param valueType the Java type of a part's content
     * @param codec     encodes and decodes a part's content in the current data version
     * @return the kind
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the name breaks the rules described on {@link PartKind}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <P> PartKind<P> of(@NotNull final String name,
                                     @NotNull final Class<P> valueType,
                                     @NotNull final Codec<P> codec) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(valueType, "valueType");
        Objects.requireNonNull(codec, "codec");
        final String problem = nameProblem(name);
        if (problem != null) {
            throw new IllegalArgumentException("Invalid part kind name \"" + name + "\": " + problem);
        }
        return new PartKind<>(name, valueType, codec);
    }

    /**
     * Returns the kind's name, the first segment of its keys.
     *
     * @return the name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the Java type of a part's content.
     *
     * @return the value type
     */
    @NotNull
    @Contract(pure = true)
    public Class<P> valueType() {
        return this.valueType;
    }

    /**
     * Returns the codec of a part's content in the current data version.
     *
     * @return the codec
     */
    @NotNull
    @Contract(pure = true)
    public Codec<P> codec() {
        return this.codec;
    }

    /**
     * Returns the key of a part of this kind.
     *
     * <p>{@code GRID.key("ground", "3,-2")} is {@code grid/ground/3,-2}.
     *
     * @param segments the segments after the kind name; none for the one part of a kind that has only one
     * @return the key
     * @throws NullPointerException     if {@code segments} or one of them is {@code null}
     * @throws IllegalArgumentException if a segment contains {@code /}, or the key breaks the rules described on
     *                                  {@link PartKey}
     */
    @NotNull
    @Contract("_ -> new")
    public PartKey key(@NotNull final String... segments) {
        Objects.requireNonNull(segments, "segments");
        final StringBuilder key = new StringBuilder(this.name);
        for (final String segment : segments) {
            if (Objects.requireNonNull(segment, "segment").indexOf('/') >= 0) {
                throw new IllegalArgumentException("A segment of a part key has no \"/\"; pass \"" + segment
                        + "\" as separate segments");
            }
            key.append('/').append(segment);
        }
        return PartKey.of(key.toString());
    }

    /**
     * Returns the Aether Datafixers type reference under which the data fixes of this kind are registered for a
     * document type.
     *
     * <p>The id is {@code <document type id>/<kind name>}, for example {@code acme.maps:map/grid}. A part stored in an
     * older data version is migrated with the fixes registered under this reference, part by part, by the bootstrap
     * the document type declares with {@link DocumentSpec#data}. The head is migrated under the document type's own
     * {@linkplain DocumentType#typeReference() type reference}.
     *
     * @param document the document type the kind belongs to
     * @return the type reference
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TypeReference typeReference(@NotNull final DocumentType<?> document) {
        Objects.requireNonNull(document, "document");
        return new TypeReference(document.id() + "/" + this.name);
    }

    /**
     * Compares the name and the value type.
     *
     * @param other the other object
     * @return {@code true} if {@code other} is a kind with the same name and value type
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof PartKind<?> kind && this.name.equals(kind.name)
                && this.valueType.equals(kind.valueType);
    }

    /**
     * Returns a hash code of the name and the value type.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.name, this.valueType);
    }

    /**
     * Returns the name and the value type.
     *
     * @return for example {@code PartKind[grid: Chunk]}
     */
    @NotNull
    @Override
    public String toString() {
        return "PartKind[" + this.name + ": " + this.valueType.getSimpleName() + "]";
    }

    /**
     * Describes the first rule a text breaks as a kind name.
     *
     * @param name the text
     * @return the problem as a phrase, or {@code null} if the text is a valid kind name
     */
    @Nullable
    static String nameProblem(@NotNull final String name) {
        if (name.isEmpty()) {
            return "a kind name is not empty";
        }
        if (name.length() > MAX_NAME_LENGTH) {
            return "a kind name has at most " + MAX_NAME_LENGTH + " characters; this one has " + name.length();
        }
        if (name.charAt(0) < 'a' || name.charAt(0) > 'z') {
            return "a kind name starts with a lower-case letter a-z";
        }
        for (int index = 1; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (character == '-') {
                if (index == name.length() - 1 || name.charAt(index + 1) == '-') {
                    return "a hyphen in a kind name stands alone between letters or digits";
                }
            } else if ((character < 'a' || character > 'z') && (character < '0' || character > '9')) {
                return "a kind name has only lower-case letters a-z, digits and single inner hyphens";
            }
        }
        return null;
    }

    /**
     * Derives the codec of a record value type.
     *
     * @param <P>       the Java type of a part's content
     * @param valueType the record type
     * @return the derived codec
     * @throws IllegalArgumentException if no codec can be derived
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <P> Codec<P> derive(@NotNull final Class<P> valueType) {
        return (Codec<P>) RecordCodecs.derive((Class) valueType);
    }
}
