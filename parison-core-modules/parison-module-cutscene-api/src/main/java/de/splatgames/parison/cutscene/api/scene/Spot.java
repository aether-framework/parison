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

package de.splatgames.parison.cutscene.api.scene;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.internal.StoredCodec;
import de.splatgames.parison.cutscene.api.internal.StoredObject;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A place in a scene as a person picked it: a named place of a map, a cell, a free position, or near somebody.
 *
 * <p>A spot is asked for what it is, with {@link #as(Kind)}. Later versions add kinds, so code handles the kinds it
 * knows and says so about the rest.
 *
 * <p>Where the spot is in pixels is not known here: a named place moves with its map. An export reads the position
 * from {@link de.splatgames.parison.cutscene.api.export.ExportedStep#spot(Spot)}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Spot {

    /**
     * A named place or area of a map; the spot follows it when it is moved.
     */
    @NotNull
    public static final Kind<LocationRef> PLACE = new Kind<>("place", LocationRef.class);

    /**
     * A cell of a map.
     */
    @NotNull
    public static final Kind<Cell> CELL = new Kind<>("cell", Cell.class);

    /**
     * A free position on a map.
     */
    @NotNull
    public static final Kind<Free> FREE = new Kind<>("free", Free.class);

    /**
     * Next to somebody of the cast, wherever they stand then.
     */
    @NotNull
    public static final Kind<Near> NEAR = new Kind<>("near", Near.class);

    /**
     * The known fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("at", "location", "map", "x", "y", "who", "direction", "layer");

    /**
     * The codec: {@code {"at": "place", "location": ...}}, {@code {"at": "cell", "map": ..., "x": 3, "y": 4}},
     * {@code {"at": "free", "map": ..., "x": 48.5, "y": 64}} or
     * {@code {"at": "near", "who": "mira", "direction": [1, 0]}}, each with an optional {@code "layer"}. It
     * refuses a kind it does not know; a scene that holds such a spot keeps it as it is.
     */
    @NotNull
    public static final Codec<Spot> CODEC = new StoredCodec<>("spot", Spot::write, Spot::read);

    /**
     * Encodes a direction.
     */
    @NotNull
    private static final Codec<Point> DIRECTION = new StoredCodec<>("direction", Spot::writeDirection,
            Spot::readDirection);

    /**
     * The kind.
     */
    @NotNull
    private final Kind<?> kind;

    /**
     * What the spot is, of the kind's type.
     */
    @NotNull
    private final Object value;

    /**
     * The map layer, or {@code null} for the usual one.
     */
    @Nullable
    private final String layer;

    /**
     * What else was stored.
     */
    @NotNull
    private final StoredObject rest;

    /**
     * Creates a spot.
     *
     * @param kind  the kind
     * @param value what it is
     * @param layer the map layer, or {@code null}
     * @param rest  what else was stored
     */
    private Spot(@NotNull final Kind<?> kind, @NotNull final Object value, @Nullable final String layer,
                 @NotNull final StoredObject rest) {
        this.kind = kind;
        this.value = value;
        this.layer = layer;
        this.rest = rest;
    }

    /**
     * Returns a spot that was not read.
     *
     * @param kind  the kind
     * @param value what it is
     * @return the spot
     */
    @NotNull
    private static Spot of(@NotNull final Kind<?> kind, @NotNull final Object value) {
        return new Spot(kind, value, null, StoredObject.empty(FIELDS));
    }

    /**
     * Returns a named place or area of a map.
     *
     * @param place the place
     * @return the spot
     * @throws NullPointerException if {@code place} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Spot place(@NotNull final LocationRef place) {
        return of(PLACE, Objects.requireNonNull(place, "place"));
    }

    /**
     * Returns a cell of a map.
     *
     * @param map the map
     * @param x   the column
     * @param y   the row
     * @return the spot
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Spot cell(@NotNull final DocumentRef map, final int x, final int y) {
        return of(CELL, new Cell(map, x, y));
    }

    /**
     * Returns a free position on a map.
     *
     * @param map the map
     * @param x   the pixels from the left
     * @param y   the pixels from the top
     * @return the spot
     * @throws NullPointerException     if {@code map} is {@code null}
     * @throws IllegalArgumentException if a coordinate is not finite
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Spot free(@NotNull final DocumentRef map, final double x, final double y) {
        return of(FREE, new Free(map, x, y));
    }

    /**
     * Returns a spot next to somebody, on the side that suits.
     *
     * @param who the id of the cast member
     * @return the spot
     * @throws NullPointerException if {@code who} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Spot near(@NotNull final String who) {
        return of(NEAR, new Near(who, Optional.empty()));
    }

    /**
     * Returns a spot on one side of somebody.
     *
     * @param who       the id of the cast member
     * @param direction the side, as a direction from them; {@code (1, 0)} is to the right
     * @return the spot
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Spot near(@NotNull final String who, @NotNull final Point direction) {
        return of(NEAR, new Near(who, Optional.of(direction)));
    }

    /**
     * Returns this spot on one layer of a map with several levels.
     *
     * @param mapLayer the stable id of the map layer
     * @return the copy
     * @throws NullPointerException if {@code mapLayer} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Spot withLayer(@NotNull final String mapLayer) {
        return new Spot(this.kind, this.value, Objects.requireNonNull(mapLayer, "mapLayer"),
                this.rest.without("layer"));
    }

    /**
     * Returns the spot as one kind.
     *
     * @param <V>    the value type
     * @param wanted the kind, such as {@link #NEAR}
     * @return what the spot is, or empty if it is of another kind
     * @throws NullPointerException if {@code wanted} is {@code null}
     */
    @NotNull
    public <V> Optional<V> as(@NotNull final Kind<V> wanted) {
        return Objects.requireNonNull(wanted, "wanted").type.isInstance(this.value)
                ? Optional.of(wanted.type.cast(this.value)) : Optional.empty();
    }

    /**
     * Returns the map layer.
     *
     * @return the stable id of the layer, or empty for the one figures usually stand on
     */
    @NotNull
    public Optional<String> layer() {
        return Optional.ofNullable(this.layer);
    }

    /**
     * Returns the stored fields this version does not know.
     *
     * @return their names; empty for a spot that was not read
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        return this.rest.unknownFields();
    }

    /**
     * Writes a spot.
     *
     * @param spot the spot
     * @return the JSON
     */
    @NotNull
    private static ObjectNode write(@NotNull final Spot spot) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("at", spot.kind.name);
        spot.as(PLACE).ifPresent(place -> node.set("location", StoredObject.encode(LocationRef.CODEC, place)));
        spot.as(CELL).ifPresent(cell -> {
            node.set("map", StoredObject.encode(DocumentRef.CODEC, cell.map()));
            node.put("x", cell.x());
            node.put("y", cell.y());
        });
        spot.as(FREE).ifPresent(free -> {
            node.set("map", StoredObject.encode(DocumentRef.CODEC, free.map()));
            node.set("x", StoredObject.number(free.x()));
            node.set("y", StoredObject.number(free.y()));
        });
        spot.as(NEAR).ifPresent(near -> {
            node.put("who", near.who());
            near.direction().ifPresent(direction -> node.set("direction", writeDirection(direction)));
        });
        if (spot.layer != null) {
            node.put("layer", spot.layer);
        }
        return spot.rest.write(node);
    }

    /**
     * Reads a spot.
     *
     * @param node the JSON
     * @return the spot
     * @throws IllegalArgumentException if it is malformed or of an unknown kind
     */
    @NotNull
    private static Spot read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        final String at = Objects.requireNonNullElse(stored.text("at"), "");
        final Spot spot = switch (at) {
            case "place" -> of(PLACE, needed(stored.read("location", LocationRef.CODEC), "location"));
            case "cell" -> cell(needed(stored.read("map", DocumentRef.CODEC), "map"),
                    needed(stored.whole("x", Integer.MIN_VALUE).stream().boxed().findFirst().orElse(null), "x"),
                    needed(stored.whole("y", Integer.MIN_VALUE).stream().boxed().findFirst().orElse(null), "y"));
            case "free" -> free(needed(stored.read("map", DocumentRef.CODEC), "map"),
                    needed(stored.decimal("x").stream().boxed().findFirst().orElse(null), "x"),
                    needed(stored.decimal("y").stream().boxed().findFirst().orElse(null), "y"));
            case "near" -> of(NEAR, new Near(needed(stored.text("who"), "who"),
                    Optional.ofNullable(stored.read("direction", DIRECTION))));
            default -> throw new IllegalArgumentException("no spot of the kind \"" + at + "\" is known");
        };
        final String layer = stored.text("layer");
        stored.requireReadable();
        return new Spot(spot.kind, spot.value, layer, stored);
    }

    /**
     * Refuses a missing field.
     *
     * @param <A>   the value type
     * @param value the value, or {@code null}
     * @param name  the field's name
     * @return the value
     * @throws IllegalArgumentException if it is {@code null}
     */
    @NotNull
    private static <A> A needed(@Nullable final A value, @NotNull final String name) {
        if (value == null) {
            throw new IllegalArgumentException("\"" + name + "\" is missing or cannot be read");
        }
        return value;
    }

    /**
     * Writes a direction.
     *
     * @param direction the direction
     * @return the JSON
     */
    @NotNull
    private static ArrayNode writeDirection(@NotNull final Point direction) {
        return JsonNodeFactory.instance.arrayNode().add(StoredObject.number(direction.x()))
                .add(StoredObject.number(direction.y()));
    }

    /**
     * Reads a direction.
     *
     * @param node the JSON
     * @return the direction
     * @throws IllegalArgumentException if it is malformed
     */
    @NotNull
    private static Point readDirection(@NotNull final JsonNode node) {
        if (!node.isArray() || node.size() != 2 || !node.get(0).isNumber() || !node.get(1).isNumber()) {
            throw new IllegalArgumentException("a direction is two numbers");
        }
        return new Point(node.get(0).doubleValue(), node.get(1).doubleValue());
    }

    /**
     * Compares kind, place and layer, and the fields this version does not know.
     *
     * @param other the other object
     * @return {@code true} if both are the same spot
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Spot that && write(this).equals(write(that));
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.kind.name, this.value, this.layer);
    }

    /**
     * Returns the stored form, for messages and logs.
     *
     * @return the JSON
     */
    @NotNull
    @Override
    public String toString() {
        return write(this).toString();
    }

    /**
     * A kind of spot.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param <V> what a spot of the kind is
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Kind<V> {

        /**
         * The name in the stored form.
         */
        @NotNull
        private final String name;

        /**
         * The value type.
         */
        @NotNull
        private final Class<V> type;

        /**
         * Creates a kind.
         *
         * @param name the name in the stored form
         * @param type the value type
         */
        private Kind(@NotNull final String name, @NotNull final Class<V> type) {
            this.name = name;
            this.type = type;
        }

        /**
         * Returns the name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String toString() {
            return this.name;
        }
    }

    /**
     * A cell of a map.
     *
     * @param map the map
     * @param x   the column
     * @param y   the row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Cell(@NotNull DocumentRef map, int x, int y) {

        /**
         * Checks the map.
         *
         * @throws NullPointerException if the map is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Cell {
            Objects.requireNonNull(map, "map");
        }
    }

    /**
     * A free position on a map.
     *
     * @param map the map
     * @param x   the pixels from the left
     * @param y   the pixels from the top
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Free(@NotNull DocumentRef map, double x, double y) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException     if the map is {@code null}
         * @throws IllegalArgumentException if a coordinate is not finite
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Free {
            Objects.requireNonNull(map, "map");
            if (!Double.isFinite(x) || !Double.isFinite(y)) {
                throw new IllegalArgumentException("A position has finite coordinates, not " + x + "," + y);
            }
        }
    }

    /**
     * A spot next to somebody.
     *
     * @param who       the id of the cast member
     * @param direction the side they are approached from, or empty for the one that suits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Near(@NotNull String who, @NotNull Optional<Point> direction) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Near {
            Objects.requireNonNull(who, "who");
            Objects.requireNonNull(direction, "direction");
        }
    }
}
