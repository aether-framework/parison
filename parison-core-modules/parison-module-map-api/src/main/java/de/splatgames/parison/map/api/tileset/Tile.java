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

package de.splatgames.parison.map.api.tileset;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.map.api.extension.TileDataKind;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One tile of a tileset that carries something: a class, properties, its own image, collision shapes or an
 * animation.
 *
 * <p>A module's typed data per tile in {@link TileDataKind.Form#PAYLOAD} lives in {@link #payloads()}, decoded with
 * {@link ContributedPayload#CODEC}: Parison migrates each with its contributor's fixes and keeps it untouched while the
 * contributor is absent; a TSX never carries it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id            the tile's local id in its tileset, at least 0
 * @param type          the class, which Tiled writes as {@code type} or {@code class}; empty for none
 * @param probability   the chance the terrain tools pick the tile, 1 by default
 * @param rect          the part of the tile's own image it shows, if written
 * @param properties    the custom properties, in order
 * @param image         the tile's own image, in an image collection
 * @param collision     the tile's collision shapes, if it has any
 * @param animation     the frames of the tile's animation, in order; empty if it has none
 * @param form          how the file wrote the {@code <tile>} element, where that is not Tiled's way
 * @param animationForm how the file wrote the {@code <animation>} element, where that is not Tiled's way
 * @param payloads      the data other modules keep on the tile, at most one per payload type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tileset#tiles()
 */
public record Tile(int id,
                   @NotNull String type,
                   double probability,
                   @NotNull Optional<TileRect> rect,
                   @NotNull @Unmodifiable List<Property> properties,
                   @NotNull Optional<Image> image,
                   @NotNull Optional<TileCollision> collision,
                   @NotNull @Unmodifiable List<Frame> animation,
                   @NotNull Optional<SourceForm> form,
                   @NotNull Optional<SourceForm> animationForm,
                   @NotNull @Unmodifiable List<ContributedPayload> payloads) {

    /**
     * The codec: the record's derived codec, which leaves {@code payloads} out when there are none, so tilesets stored
     * before tiles had payloads keep their form.
     */
    @NotNull
    public static final Codec<Tile> CODEC = new TileCodec(RecordCodecs.derive(Tile.class));

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if the id is negative, the probability is negative or not finite, or two
     *                                  payloads share a type
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Tile {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(rect, "rect");
        properties = List.copyOf(properties);
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(collision, "collision");
        animation = List.copyOf(animation);
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(animationForm, "animationForm");
        payloads = List.copyOf(payloads);
        if (payloads.stream().map(ContributedPayload::type).distinct().count() != payloads.size()) {
            throw new IllegalArgumentException("A tile keeps at most one payload of each type");
        }
        if (id < 0) {
            throw new IllegalArgumentException("A tile's id is at least 0, not " + id);
        }
        if (!(probability >= 0.0) || !Double.isFinite(probability)) {
            throw new IllegalArgumentException("A tile's probability is a finite number of at least 0");
        }
    }

    /**
     * Creates a tile without payloads.
     *
     * @param id            the tile's local id
     * @param type          the class
     * @param probability   the chance the terrain tools pick the tile
     * @param rect          the part of the tile's own image it shows
     * @param properties    the custom properties
     * @param image         the tile's own image
     * @param collision     the collision shapes
     * @param animation     the frames of the animation
     * @param form          how the file wrote the tile
     * @param animationForm how the file wrote the animation
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException as the canonical constructor does
     */
    public Tile(final int id,
                @NotNull final String type,
                final double probability,
                @NotNull final Optional<TileRect> rect,
                @NotNull final List<Property> properties,
                @NotNull final Optional<Image> image,
                @NotNull final Optional<TileCollision> collision,
                @NotNull final List<Frame> animation,
                @NotNull final Optional<SourceForm> form,
                @NotNull final Optional<SourceForm> animationForm) {
        this(id, type, probability, rect, properties, image, collision, animation, form, animationForm, List.of());
    }

    /**
     * Returns a copy with other payloads.
     *
     * @param newPayloads the payloads, at most one per type
     * @return the tile
     * @throws NullPointerException if {@code newPayloads} or one of them is {@code null}
     * @throws IllegalArgumentException if two payloads share a type
     */
    @NotNull
    @Contract("_ -> new")
    public Tile withPayloads(@NotNull final List<ContributedPayload> newPayloads) {
        return new Tile(this.id, this.type, this.probability, this.rect, this.properties, this.image, this.collision,
                this.animation, this.form, this.animationForm, newPayloads);
    }

    /**
     * Returns the payload of a type.
     *
     * @param payloadType the type
     * @return the payload, or empty if the tile keeps none of the type
     * @throws NullPointerException if {@code payloadType} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<ContributedPayload> payload(@NotNull final PayloadType payloadType) {
        Objects.requireNonNull(payloadType, "payloadType");
        return this.payloads.stream().filter(payload -> payload.type().equals(payloadType)).findFirst();
    }

    /**
     * The codec of {@link #CODEC}.
     *
     * <p>The class is stateless and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TileCodec implements Codec<Tile> {

        /**
         * The record's derived codec.
         */
        @NotNull
        private final Codec<Tile> derived;

        /**
         * Creates the codec.
         *
         * @param derived the record's derived codec
         */
        TileCodec(@NotNull final Codec<Tile> derived) {
            this.derived = derived;
        }

        /**
         * Encodes a tile, without its payloads when it has none.
         *
         * @param <T>    the format
         * @param input  the tile
         * @param ops    the format's operations
         * @param prefix the value to encode into
         * @return the encoding
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Tile input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            final DataResult<T> encoded = this.derived.encode(input, ops, prefix);
            return input.payloads().isEmpty() ? encoded.map(value -> ops.remove(value, "payloads")) : encoded;
        }

        /**
         * Decodes a tile; a missing {@code payloads} is none.
         *
         * @param <T>   the format
         * @param ops   the format's operations
         * @param input the encoding
         * @return the tile
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Tile, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            return this.derived.decode(ops, input);
        }

        /**
         * Names the codec.
         *
         * @return {@code Tile.CODEC}
         */
        @NotNull
        @Override
        public String toString() {
            return "Tile.CODEC";
        }
    }
}
