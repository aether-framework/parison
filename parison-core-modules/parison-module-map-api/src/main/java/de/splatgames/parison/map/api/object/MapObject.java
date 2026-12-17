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

package de.splatgames.parison.map.api.object;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.internal.Fields;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One object of an object layer, or one collision shape of a tile: a rectangle, ellipse, point, polygon, polyline,
 * text, capsule, or a tile drawn as an object.
 *
 * <p>An object of a map lives in the layer's {@link de.splatgames.parison.module.api.parts.object.ObjectSet} under a
 * stable id that never changes; {@link #tmxId()} is the integer id Tiled gives it, kept from the file and written back.
 * Positions and sizes are in pixels; the position is the anchor by which the object is filed into a bucket.
 * {@link #order()} keeps the order of the objects in their layer, which Tiled draws in for {@code draworder="index"}
 * and writes them in.
 *
 * <h2>Payloads</h2>
 * A module that contributes an object kind keeps data beyond Tiled's properties in a
 * {@link ContributedPayload} of its own type. The codec decodes them with {@link ContributedPayload#CODEC}, so Parison
 * migrates each with its contributor's fixes and keeps it untouched while the contributor is absent. A TMX export
 * leaves them out and a TMX import has none: they live in Parison's own data, as data layers do.
 *
 * <h2>Defaults</h2>
 * A width and height of 0 are not written, nor a rotation of 0, an opacity of 1, a visible object's visibility, a
 * gid of 0, an empty name or type; {@link #CODEC} leaves the same fields out.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param x          the horizontal position in pixels
 * @param y          the vertical position in pixels
 * @param tmxId      the id Tiled gives the object, unique in its map; 0 for an object Tiled has not numbered
 * @param order      the object's place in its layer, compared as text; see {@link OrderKeys}
 * @param name       the name; empty for none
 * @param type       the class, which Tiled writes as {@code type} or {@code class}; empty for none
 * @param shape      the shape
 * @param width      the width in pixels
 * @param height     the height in pixels
 * @param rotation   the rotation in degrees, clockwise around the position
 * @param gid        the tile of a tile object with its flip bits, as an unsigned 32-bit number; 0 for none
 * @param visible    whether the object is shown
 * @param opacity    the opacity from 0 to 1
 * @param template   the path of the template the object is an instance of, as written; empty for none
 * @param points     the points of a polygon or polyline, relative to the position
 * @param text       the text of a text object
 * @param properties the custom properties, in order
 * @param form       how the file wrote the object, where that is not Tiled's way
 * @param payloads   the data other modules keep on the object, at most one per payload type; Tiled's files never
 *                   carry them
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record MapObject(double x,
                        double y,
                        int tmxId,
                        @NotNull String order,
                        @NotNull String name,
                        @NotNull String type,
                        @NotNull ObjectShape shape,
                        double width,
                        double height,
                        double rotation,
                        long gid,
                        boolean visible,
                        double opacity,
                        @NotNull Optional<String> template,
                        @NotNull @Unmodifiable List<Point> points,
                        @NotNull Optional<TextStyle> text,
                        @NotNull @Unmodifiable List<Property> properties,
                        @NotNull Optional<SourceForm> form,
                        @NotNull @Unmodifiable List<ContributedPayload> payloads) implements Anchored {

    /**
     * The greatest gid: an unsigned 32-bit number.
     */
    public static final long MAX_GID = 0xFFFF_FFFFL;

    /**
     * The codec, which leaves out every field that holds its default and writes points as a flat list of numbers:
     * {@code {"x": 32.0, "y": 48.0, "tmxId": 7, "order": "a0", "type": "door", "width": 16.0, "height": 8.0}}.
     */
    @NotNull
    public static final Codec<MapObject> CODEC = new ObjectCodec();

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if a number is not finite, the id is negative, the gid is not an unsigned 32-bit
     *                                  number, the opacity lies outside 0 to 1, or two payloads share a type
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MapObject {
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(template, "template");
        points = List.copyOf(points);
        Objects.requireNonNull(text, "text");
        properties = List.copyOf(properties);
        Objects.requireNonNull(form, "form");
        payloads = List.copyOf(payloads);
        if (payloads.stream().map(ContributedPayload::type).distinct().count() != payloads.size()) {
            throw new IllegalArgumentException("An object keeps at most one payload of each type");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width) || !Double.isFinite(height)
                || !Double.isFinite(rotation)) {
            throw new IllegalArgumentException("An object's position, size and rotation are finite");
        }
        if (tmxId < 0) {
            throw new IllegalArgumentException("An object's Tiled id is at least 0, not " + tmxId);
        }
        if (gid < 0 || gid > MAX_GID) {
            throw new IllegalArgumentException("A gid is an unsigned 32-bit number, not " + gid);
        }
        if (!(opacity >= 0.0 && opacity <= 1.0)) {
            throw new IllegalArgumentException("An object's opacity lies from 0 to 1, not " + opacity);
        }
    }

    /**
     * Creates an object without payloads.
     *
     * @param x          the horizontal position in pixels
     * @param y          the vertical position in pixels
     * @param tmxId      the id Tiled gives the object
     * @param order      the object's place in its layer
     * @param name       the name
     * @param type       the class
     * @param shape      the shape
     * @param width      the width in pixels
     * @param height     the height in pixels
     * @param rotation   the rotation in degrees
     * @param gid        the tile of a tile object, or 0
     * @param visible    whether the object is shown
     * @param opacity    the opacity from 0 to 1
     * @param template   the template's path, or empty
     * @param points     the points of a polygon or polyline
     * @param text       the text of a text object
     * @param properties the custom properties
     * @param form       how the file wrote the object
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException as the canonical constructor does
     */
    public MapObject(final double x,
                     final double y,
                     final int tmxId,
                     @NotNull final String order,
                     @NotNull final String name,
                     @NotNull final String type,
                     @NotNull final ObjectShape shape,
                     final double width,
                     final double height,
                     final double rotation,
                     final long gid,
                     final boolean visible,
                     final double opacity,
                     @NotNull final Optional<String> template,
                     @NotNull final List<Point> points,
                     @NotNull final Optional<TextStyle> text,
                     @NotNull final List<Property> properties,
                     @NotNull final Optional<SourceForm> form) {
        this(x, y, tmxId, order, name, type, shape, width, height, rotation, gid, visible, opacity, template, points,
                text, properties, form, List.of());
    }

    /**
     * Returns a copy with other payloads.
     *
     * @param newPayloads the payloads, at most one per type
     * @return the object
     * @throws NullPointerException if {@code newPayloads} or one of them is {@code null}
     * @throws IllegalArgumentException if two payloads share a type
     */
    @NotNull
    @Contract("_ -> new")
    public MapObject withPayloads(@NotNull final List<ContributedPayload> newPayloads) {
        return new MapObject(this.x, this.y, this.tmxId, this.order, this.name, this.type, this.shape, this.width,
                this.height, this.rotation, this.gid, this.visible, this.opacity, this.template, this.points,
                this.text, this.properties, this.form, newPayloads);
    }

    /**
     * Returns the payload of a type.
     *
     * @param payloadType the type
     * @return the payload, or empty if the object keeps none of the type
     * @throws NullPointerException if {@code payloadType} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<ContributedPayload> payload(@NotNull final PayloadType payloadType) {
        Objects.requireNonNull(payloadType, "payloadType");
        return this.payloads.stream().filter(payload -> payload.type().equals(payloadType)).findFirst();
    }

    /**
     * Returns a rectangle object with no name, class, properties or form.
     *
     * @param tmxId  the Tiled id
     * @param order  the place in the layer
     * @param x      the horizontal position
     * @param y      the vertical position
     * @param width  the width
     * @param height the height
     * @return the object
     * @throws NullPointerException if {@code order} is {@code null}
     * @throws IllegalArgumentException if a number is out of range
     */
    @NotNull
    @Contract("_, _, _, _, _, _ -> new")
    public static MapObject rectangle(final int tmxId,
                                      @NotNull final String order,
                                      final double x,
                                      final double y,
                                      final double width,
                                      final double height) {
        return new MapObject(x, y, tmxId, order, "", "", ObjectShape.RECTANGLE, width, height, 0.0, 0L, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), List.of(), Optional.empty());
    }

    /**
     * Returns a copy with another Tiled id.
     *
     * @param id the Tiled id, at least 0
     * @return the copy
     * @throws IllegalArgumentException if {@code id} is negative
     */
    @NotNull
    @Contract("_ -> new")
    public MapObject withTmxId(final int id) {
        return new MapObject(this.x, this.y, id, this.order, this.name, this.type, this.shape, this.width, this.height,
                this.rotation, this.gid, this.visible, this.opacity, this.template, this.points, this.text,
                this.properties, this.form, this.payloads);
    }

    /**
     * Tells whether the object draws a tile.
     *
     * @return {@code true} if it has a gid
     */
    @Contract(pure = true)
    public boolean isTile() {
        return this.gid != 0L;
    }

    /**
     * The codec of {@link MapObject}, described there.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ObjectCodec implements Codec<MapObject> {

        /**
         * The codec of a text, derived from the record.
         */
        @NotNull
        private static final Codec<TextStyle> TEXT = RecordCodecs.derive(TextStyle.class);

        /**
         * Creates the codec; {@link MapObject#CODEC} holds the one instance.
         */
        ObjectCodec() {
            // Stateless.
        }

        /**
         * Encodes an object, leaving out every default.
         *
         * @param <T>    the data representation
         * @param input  the object
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded map, or the error of a nested value
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final MapObject input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            try {
                final double[] points = new double[input.points().size() * 2];
                for (int index = 0; index < input.points().size(); index++) {
                    points[2 * index] = input.points().get(index).x();
                    points[2 * index + 1] = input.points().get(index).y();
                }
                final Fields.Out<T> out = new Fields.Out<>(ops, "MapObject")
                        .number("x", input.x())
                        .number("y", input.y())
                        .integer("tmxId", input.tmxId())
                        .string("order", input.order())
                        .nonEmpty("name", input.name())
                        .nonEmpty("type", input.type());
                if (input.shape() != ObjectShape.RECTANGLE) {
                    out.string("shape", input.shape().fileName());
                }
                out.number("width", input.width(), 0.0)
                        .number("height", input.height(), 0.0)
                        .number("rotation", input.rotation(), 0.0);
                if (input.gid() != 0L) {
                    out.integer("gid", input.gid());
                }
                out.bool("visible", input.visible(), true)
                        .number("opacity", input.opacity(), 1.0)
                        .optional("template", input.template(), Codecs.STRING)
                        .numbers("points", points)
                        .optional("text", input.text(), TEXT)
                        .list("properties", input.properties(), Property.CODEC)
                        .optional("form", input.form(), Fields.SOURCE_FORM)
                        .list("payloads", input.payloads(), ContributedPayload.CODEC);
                return DataResult.success(out.build());
            } catch (final Fields.Failure failure) {
                return DataResult.error(failure.getMessage());
            }
        }

        /**
         * Decodes an object, reading a missing field as its default.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the encoded map
         * @return the object paired with the representation's empty value, or the first error
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<MapObject, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            try {
                final Fields.In<T> in = new Fields.In<>(ops, input, "MapObject");
                final String shapeName = in.string("shape", ObjectShape.RECTANGLE.fileName());
                final ObjectShape shape = ObjectShape.ofFileName(shapeName).orElseThrow(
                        () -> new Fields.Failure("MapObject.shape: \"" + shapeName + "\" is no shape"));
                final double[] flat = in.numbers("points");
                if (flat.length % 2 != 0) {
                    throw new Fields.Failure("MapObject.points: an odd count of numbers");
                }
                final List<Point> points = new ArrayList<>(flat.length / 2);
                for (int index = 0; index < flat.length; index += 2) {
                    points.add(new Point(flat[index], flat[index + 1]));
                }
                return DataResult.success(Pair.of(new MapObject(in.number("x", null), in.number("y", null),
                        (int) in.integer("tmxId", 0L, 0L, Integer.MAX_VALUE), in.string("order", null),
                        in.string("name", ""), in.string("type", ""), shape, in.number("width", 0.0),
                        in.number("height", 0.0), in.number("rotation", 0.0), in.integer("gid", 0L, 0L, MAX_GID),
                        in.bool("visible", true), in.number("opacity", 1.0), in.optional("template", Codecs.STRING),
                        points, in.optional("text", TEXT), in.list("properties", Property.CODEC),
                        in.optional("form", Fields.SOURCE_FORM), in.list("payloads", ContributedPayload.CODEC)),
                        ops.empty()));
            } catch (final Fields.Failure | IllegalArgumentException failure) {
                return DataResult.error(failure.getMessage());
            }
        }

        /**
         * Names the codec.
         *
         * @return {@code MapObject.CODEC}
         */
        @NotNull
        @Override
        public String toString() {
            return "MapObject.CODEC";
        }
    }
}
