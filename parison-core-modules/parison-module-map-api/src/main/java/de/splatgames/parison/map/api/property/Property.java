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

package de.splatgames.parison.map.api.property;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.internal.Fields;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.UUID;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A custom property of a map, layer, object, tileset, tile, wang set or wang color, as Tiled defines them.
 *
 * <p>Properties are kept as an ordered list, in the order their file wrote them; new ones are added at the end. The
 * value is kept as the text Tiled writes for it, so {@code 0.30} stays {@code 0.30}; {@link #asLong()},
 * {@link #asDouble()} and {@link #asBoolean()} read it typed.
 *
 * <h2>Types</h2>
 * <ul>
 *   <li>{@code string} (the default), {@code int}, {@code float}, {@code bool} ({@code true} or {@code false}),
 *       {@code color} ({@code #AARRGGBB}, or empty for none) and {@code object} (the Tiled id of an object of the
 *       same map, {@code 0} for none): the value is the text.</li>
 *   <li>{@code file}: the value is the path as written, relative to the file; {@link #file()} or {@link #document()}
 *       names what it resolved to, and a writer writes the path to it.</li>
 *   <li>{@code class}: {@link #propertyType()} names the class, {@link #members()} hold the members that were set.</li>
 *   <li>{@code list}: {@link #items()} hold the items, each a property without a name.</li>
 * </ul>
 * A type the reader does not know is kept as it is, with its value.
 *
 * <h2>Locations</h2>
 * A location field of a schema is stored as a {@code string} property whose value is
 * {@code <map document id>#<object id>}. {@link #location()} reads such a value, and {@link #CODEC} marks every such
 * property, nested members and list items included, with {@link MapApi#LOCATION_KIND} and the value as its target. The
 * core therefore indexes the locations a map's own objects name, and a live delete of an object another object names,
 * on the same map or on another, is refused like one a document of another module names. Only a value whose map part
 * is a document id in the server's form, a UUID such as {@code 019a0000-0000-7000-8000-000000000001}, counts, so text
 * such as {@code C#major} stays plain text.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name         the name; empty for the item of a list
 * @param type         the type, such as {@code string} or {@code float}
 * @param propertyType the custom type a {@code class} or an enum property names, if any
 * @param value        the value as Tiled writes it; empty for classes and lists
 * @param members      the members of a class value that were set, in order
 * @param items        the items of a list value, in order
 * @param file         the file a {@code file} property names, if it resolved to a file
 * @param document     the document a {@code file} property names, if it resolved to a document
 * @param object       the stable id of the object of the same map an {@code object} property points at, if known
 * @param form         how the file wrote the property, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Property(@NotNull String name,
                       @NotNull String type,
                       @NotNull Optional<String> propertyType,
                       @NotNull String value,
                       @NotNull @Unmodifiable List<Property> members,
                       @NotNull @Unmodifiable List<Property> items,
                       @NotNull Optional<AssetRef> file,
                       @NotNull Optional<DocumentRef> document,
                       @NotNull Optional<String> object,
                       @NotNull Optional<SourceForm> form) {

    /**
     * The type of a property that names none.
     */
    @NotNull
    public static final String STRING = "string";

    /**
     * The type of a property that points at an object of the same map.
     */
    @NotNull
    public static final String OBJECT = "object";

    /**
     * The codec, which leaves out every field that holds its default: {@code {"name": "seed", "type": "int",
     * "value": "7"}}.
     */
    @NotNull
    public static final Codec<Property> CODEC = new PropertyCodec();

    /**
     * The length of a UUID written as text, the map part of a location's value.
     */
    private static final int UUID_LENGTH = 36;

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if the type is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Property {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(propertyType, "propertyType");
        Objects.requireNonNull(value, "value");
        members = List.copyOf(members);
        items = List.copyOf(items);
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(form, "form");
        if (type.isEmpty()) {
            throw new IllegalArgumentException("A property has a type; a string property has the type \"string\"");
        }
    }

    /**
     * Returns a property of a scalar type.
     *
     * @param name  the name
     * @param type  the type, such as {@code int}
     * @param value the value as Tiled writes it
     * @return the property, without members, items, references or form
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the type is empty
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Property of(@NotNull final String name, @NotNull final String type, @NotNull final String value) {
        return new Property(name, type, Optional.empty(), value, List.of(), List.of(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Returns a string property.
     *
     * @param name  the name
     * @param value the text
     * @return the property
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Property string(@NotNull final String name, @NotNull final String value) {
        return of(name, STRING, value);
    }

    /**
     * Returns an {@code object} property that points at an object of the same map.
     *
     * <p>The value is the target's Tiled id as text, which is what Tiled and an engine read; the stable id keeps the
     * reference when Tiled ids change, and a writer writes the target's Tiled id at the time of writing. Encoded,
     * {@code Property.pointingAt("door", id, 7)} reads {@code {"name": "door", "type": "object", "value": "7",
     * "object": "<id>"}}.
     *
     * @param name   the name
     * @param target the stable id of the object it points at
     * @param tmxId  the target's Tiled id, at least 0, or 0 when it has none yet
     * @return the property
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code target} is empty or {@code tmxId} is negative
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Property pointingAt(@NotNull final String name, @NotNull final String target, final int tmxId) {
        Objects.requireNonNull(target, "target");
        if (target.isEmpty()) {
            throw new IllegalArgumentException("An object property points at an object with a stable id");
        }
        if (tmxId < 0) {
            throw new IllegalArgumentException("A Tiled id is at least 0, not " + tmxId);
        }
        return new Property(name, OBJECT, Optional.empty(), Integer.toString(tmxId), List.of(), List.of(),
                Optional.empty(), Optional.empty(), Optional.of(target), Optional.empty());
    }

    /**
     * Returns a copy with another value, which drops a kept text of the old value.
     *
     * @param newValue the value as Tiled writes it
     * @return the copy
     * @throws NullPointerException if {@code newValue} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Property withValue(@NotNull final String newValue) {
        return new Property(this.name, this.type, this.propertyType, newValue, this.members, this.items, this.file,
                this.document, this.object, this.form);
    }

    /**
     * Returns a copy that points at another object, or at none known, keeping the value text.
     *
     * @param target the stable id of the object it points at, or empty to keep only the text
     * @return the copy
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Property withObject(@NotNull final Optional<String> target) {
        return new Property(this.name, this.type, this.propertyType, this.value, this.members, this.items, this.file,
                this.document, target, this.form);
    }

    /**
     * Returns a copy with other members and items, as a reader or writer of nested values needs them.
     *
     * @param newMembers the members of a class value
     * @param newItems   the items of a list value
     * @return the copy
     * @throws NullPointerException if an argument or an element of one is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public Property withNested(@NotNull final List<Property> newMembers, @NotNull final List<Property> newItems) {
        return new Property(this.name, this.type, this.propertyType, this.value, newMembers, newItems, this.file,
                this.document, this.object, this.form);
    }

    /**
     * Reads the value as a whole number.
     *
     * @return the number, or empty if the value is not a whole decimal number
     */
    @NotNull
    @Contract(pure = true)
    public OptionalLong asLong() {
        try {
            return OptionalLong.of(Long.parseLong(this.value.strip()));
        } catch (final NumberFormatException exception) {
            return OptionalLong.empty();
        }
    }

    /**
     * Reads the value as a number.
     *
     * @return the number, or empty if the value is not a finite decimal number
     */
    @NotNull
    @Contract(pure = true)
    public OptionalDouble asDouble() {
        try {
            final double parsed = Double.parseDouble(this.value.strip());
            return Double.isFinite(parsed) ? OptionalDouble.of(parsed) : OptionalDouble.empty();
        } catch (final NumberFormatException exception) {
            return OptionalDouble.empty();
        }
    }

    /**
     * Reads the value as a boolean.
     *
     * @return {@code true} or {@code false} for those texts, empty for any other
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Boolean> asBoolean() {
        return switch (this.value) {
            case "true" -> Optional.of(Boolean.TRUE);
            case "false" -> Optional.of(Boolean.FALSE);
            default -> Optional.empty();
        };
    }

    /**
     * Returns the location a {@code string} property names, read from its value {@code <map document id>#<object id>}.
     *
     * <p>The value counts only when its map part is a document id in the server's form, a UUID written in lower case
     * as {@link UUID#toString()} writes it, and its object part is not blank; any other text, and any property of
     * another type, names no location.
     *
     * @return the location, or empty if the property names none
     * @since 0.1.0
     */
    @NotNull
    @Contract(pure = true)
    public Optional<LocationRef> location() {
        if (!STRING.equals(this.type) || !this.members.isEmpty() || !this.items.isEmpty()) {
            return Optional.empty();
        }
        final int hash = this.value.indexOf('#');
        if (hash != UUID_LENGTH || !isDocumentId(this.value.substring(0, hash))) {
            return Optional.empty();
        }
        return LocationRef.parse(this.value);
    }

    /**
     * Tells whether a text is a document id in the server's form.
     *
     * @param text the text, {@link #UUID_LENGTH} characters long
     * @return {@code true} if it reads as a UUID and writes back as the same text
     */
    @Contract(pure = true)
    private static boolean isDocumentId(@NotNull final String text) {
        try {
            return UUID.fromString(text).toString().equals(text);
        } catch (final IllegalArgumentException notUuid) {
            return false;
        }
    }

    /**
     * The codec of {@link Property}, described there.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PropertyCodec implements Codec<Property> {

        /**
         * Creates the codec; {@link Property#CODEC} holds the one instance.
         */
        PropertyCodec() {
            // Stateless.
        }

        /**
         * Encodes a property, leaving out every default; a property that names a {@link #location()} goes through
         * {@link Located#CODEC}, which marks it with {@link MapApi#LOCATION_KIND} for a search of references.
         *
         * @param <T>    the data representation
         * @param input  the property
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded map, or the error of a nested value
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Property input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            return input.location().isPresent() ? Located.CODEC.encode(input, ops, prefix) : fields(input, ops);
        }

        /**
         * Encodes a property's fields, leaving out every default; nested members and items go through
         * {@link Property#CODEC}, so their locations are marked too.
         *
         * @param <T>   the data representation
         * @param input the property
         * @param ops   the operations of the data representation
         * @return the encoded map, or the error of a nested value
         */
        @NotNull
        static <T> DataResult<T> fields(@NotNull final Property input, @NotNull final DynamicOps<T> ops) {
            try {
                final Fields.Out<T> out = new Fields.Out<>(ops, "Property");
                out.string("name", input.name());
                if (!STRING.equals(input.type())) {
                    out.string("type", input.type());
                }
                out.optional("propertyType", input.propertyType(), Codecs.STRING)
                        .nonEmpty("value", input.value())
                        .list("members", input.members(), CODEC)
                        .list("items", input.items(), CODEC)
                        .optional("file", input.file(), AssetRef.CODEC)
                        .optional("document", input.document(), DocumentRef.CODEC)
                        .optional("object", input.object(), Codecs.STRING)
                        .optional("form", input.form(), Fields.SOURCE_FORM);
                return DataResult.success(out.build());
            } catch (final Fields.Failure failure) {
                return DataResult.error(failure.getMessage());
            }
        }

        /**
         * Decodes a property, reading a missing field as its default.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the encoded map
         * @return the property paired with the representation's empty value, or the first error
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Property, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            try {
                final Fields.In<T> in = new Fields.In<>(ops, input, "Property");
                return DataResult.success(Pair.of(new Property(in.string("name", null), in.string("type", STRING),
                        in.optional("propertyType", Codecs.STRING),
                        in.string("value", ""), in.list("members", this), in.list("items", this),
                        in.optional("file", AssetRef.CODEC), in.optional("document", DocumentRef.CODEC),
                        in.optional("object", Codecs.STRING), in.optional("form", Fields.SOURCE_FORM)), ops.empty()));
            } catch (final Fields.Failure | IllegalArgumentException failure) {
                return DataResult.error(failure.getMessage());
            }
        }

        /**
         * Names the codec.
         *
         * @return {@code Property.CODEC}
         */
        @NotNull
        @Override
        public String toString() {
            return "Property.CODEC";
        }
    }

    /**
     * Holds the codec of properties that name a location, made on first use: {@link MapApi} reaches this type through
     * {@link MapObject#CODEC} while it initializes, so the reference kind is read only once a location is encoded.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Located {

        /**
         * The codec of a property that names a location, marked with {@link MapApi#LOCATION_KIND} and the value as
         * its target.
         */
        @NotNull
        static final Codec<Property> CODEC = MapApi.LOCATION_KIND.codec(new Plain(),
                property -> property.location().map(LocationRef::target).orElse(property.value()));

        /**
         * Not instantiated.
         */
        private Located() {
        }
    }

    /**
     * The fields of a property without the dispatch on locations, which {@link Located#CODEC} marks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Plain implements Codec<Property> {

        /**
         * Creates the codec; {@link Located#CODEC} holds the one instance.
         */
        Plain() {
            // Stateless.
        }

        /**
         * Encodes a property's fields.
         *
         * @param <T>    the data representation
         * @param input  the property
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded map, or the error of a nested value
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Property input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            return PropertyCodec.fields(input, ops);
        }

        /**
         * Decodes a property as {@link Property#CODEC} does.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the encoded map
         * @return the property paired with the representation's empty value, or the first error
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Property, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            return CODEC.decode(ops, input);
        }

        /**
         * Names the codec.
         *
         * @return {@code Property.CODEC (location)}
         */
        @NotNull
        @Override
        public String toString() {
            return "Property.CODEC (location)";
        }
    }
}
