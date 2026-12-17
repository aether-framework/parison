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

package de.splatgames.parison.map.api.tilemap;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.module.api.comment.CommentAnchor;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Where a comment on a map points: the marks a person drew, the layer they were on, the cells the marks cover, and
 * the view the map was seen in, so "show as it was" brings back the camera, the layers and the variants.
 *
 * <p>It is the comment anchor of maps, {@link #ANCHOR}, stored as the payload type {@link #TYPE} in data version
 * {@link #CURRENT}. Coordinates of cells are columns and rows; free shapes (pins, lassos, arrows and sketches) are in
 * world pixels, the map's own pixel space, so they keep their place on every orientation. The marks are literal: a
 * rectangle of cells means exactly those cells.
 *
 * <h2>Stored form</h2>
 * <pre>{@code
 * {"marks": [{"kind": "rect", "x": 0, "y": 180, "width": 9, "height": 24},
 *            {"kind": "sketch", "points": [[1555, 30], [1561, 10]], "color": "#ffe240", "width": 3}],
 *  "layer": "0193…",
 *  "bounds": {"x": 0, "y": 180, "width": 102, "height": 24},
 *  "view": {"x": 640, "y": 2944, "zoom": 2, "variants": {"season": "winter"}, "layers": ["0193…", "0194…"]}}
 * }</pre>
 * {@code kind} is {@code rect} (cells {@code x}, {@code y}, {@code width}, {@code height}), {@code cells} (a list
 * {@code cells} of {@code [column, row]}), {@code pin} (a point {@code at}), {@code lasso} (a closed outline of at
 * least three {@code points}), {@code arrow} ({@code from} and {@code to}) or {@code sketch} (a freehand stroke of
 * {@code points} with a {@code color} {@code #rrggbb} and a {@code width} in screen pixels). A point is
 * {@code [x, y]}. {@code layer}, {@code bounds} and {@code view} may be left out; {@code view.x} and {@code view.y}
 * name the world point in the middle of the view.
 *
 * <h2>Limits</h2>
 * At most {@value #MAX_MARKS} marks, {@value #MAX_CELLS} cells and {@value #MAX_POINTS} points in all; coordinates are
 * finite and within a billion of the origin; a zoom above 0 and at most 64; at most {@value #MAX_VARIANTS} variants and
 * {@value #MAX_LAYERS} layers in the view; texts of at most {@value #MAX_TEXT} characters. The codec refuses anything
 * else with a message that names the field.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param marks  the marks, at least one
 * @param layer  the id of the layer the person was on, if any
 * @param bounds the cells the marks cover, if known
 * @param view   the view the map was seen in, if known
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapApi#MAP
 */
public record CommentRegion(@NotNull @Unmodifiable List<Mark> marks,
                            @NotNull Optional<String> layer,
                            @NotNull Optional<CellRect> bounds,
                            @NotNull Optional<View> view) {

    /**
     * The payload type a region is stored as.
     */
    @NotNull
    public static final PayloadType TYPE = PayloadType.of(MapApi.ID, "comment-region");

    /**
     * The current data version of regions.
     */
    @NotNull
    public static final DataVersion CURRENT = new DataVersion(1);

    /**
     * The most marks of one region.
     */
    public static final int MAX_MARKS = 64;

    /**
     * The most cells of all {@code cells} marks of one region together.
     */
    public static final int MAX_CELLS = 4096;

    /**
     * The most points of all marks of one region together.
     */
    public static final int MAX_POINTS = 16_384;

    /**
     * The most variants a view names.
     */
    public static final int MAX_VARIANTS = 16;

    /**
     * The most layers a view names.
     */
    public static final int MAX_LAYERS = 512;

    /**
     * The longest id, variant dimension or value, in characters.
     */
    public static final int MAX_TEXT = 128;

    /**
     * The farthest a coordinate lies from the origin.
     */
    private static final double MAX_COORDINATE = 1e9;

    /**
     * A color of a sketch.
     */
    @NotNull
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");

    /**
     * The codec of the stored form described on the class.
     */
    @NotNull
    public static final Codec<CommentRegion> CODEC = new RegionCodec();

    /**
     * The comment anchor of maps.
     */
    @NotNull
    public static final CommentAnchor<CommentRegion> ANCHOR = CommentAnchor.of(TYPE, CODEC);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or a mark is {@code null}
     * @throws IllegalArgumentException if there is no mark, more than {@value #MAX_MARKS}, or more cells or points
     *                                  than the limits allow
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CommentRegion {
        marks = List.copyOf(marks);
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(view, "view");
        if (marks.isEmpty() || marks.size() > MAX_MARKS) {
            throw new IllegalArgumentException("A region has 1 to " + MAX_MARKS + " marks, not " + marks.size());
        }
        int cells = 0;
        int points = 0;
        for (final Mark mark : marks) {
            if (mark instanceof final Cells listed) {
                cells += listed.cells().size();
            }
            points += mark.pointCount();
        }
        if (cells > MAX_CELLS || points > MAX_POINTS) {
            throw new IllegalArgumentException("A region holds at most " + MAX_CELLS + " cells and " + MAX_POINTS
                    + " points, not " + cells + " and " + points);
        }
        layer.ifPresent(id -> text(id, "layer"));
    }

    /**
     * Returns the region of one rectangle of cells, without a layer or a view.
     *
     * @param rect the cells
     * @return the region
     * @throws NullPointerException if {@code rect} is {@code null}
     */
    @NotNull
    public static CommentRegion of(@NotNull final CellRect rect) {
        return new CommentRegion(List.of(new Rect(rect)), Optional.empty(), Optional.of(rect), Optional.empty());
    }

    /**
     * Checks a text of the region.
     *
     * @param text  the text
     * @param field the field, for the message
     * @return the text
     * @throws IllegalArgumentException if it is empty or longer than {@value #MAX_TEXT} characters
     */
    @NotNull
    private static String text(@NotNull final String text, @NotNull final String field) {
        if (text.isEmpty() || text.length() > MAX_TEXT) {
            throw new IllegalArgumentException("The " + field + " has 1 to " + MAX_TEXT + " characters");
        }
        return text;
    }

    /**
     * Checks a coordinate of the region.
     *
     * @param value the coordinate
     * @return the coordinate
     * @throws IllegalArgumentException if it is not finite or farther than a billion from the origin
     */
    private static double coordinate(final double value) {
        if (!Double.isFinite(value) || Math.abs(value) > MAX_COORDINATE) {
            throw new IllegalArgumentException("A coordinate is finite and within " + (long) MAX_COORDINATE
                    + " of the origin, not " + value);
        }
        return value;
    }

    /**
     * One mark a person drew on the map.
     *
     * <p>Parison implements the interface; the kinds may grow with a new data version of {@link CommentRegion}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.NonExtendable
    public interface Mark {

        /**
         * Returns the kind as the stored form names it.
         *
         * @return {@code rect}, {@code cells}, {@code pin}, {@code lasso}, {@code arrow} or {@code sketch}
         */
        @NotNull
        String kind();

        /**
         * Returns how many points the mark counts toward the limit.
         *
         * @return the number of points, 0 for marks of cells
         */
        int pointCount();
    }

    /**
     * A point in world pixels.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param x the distance from the map's left edge
     * @param y the distance from the map's top edge
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record At(double x, double y) {

        /**
         * Validates the coordinates.
         *
         * @throws IllegalArgumentException if a coordinate is not finite or farther than a billion from the origin
         */
        @SuppressWarnings("RequireJavadocComplete")
        public At {
            coordinate(x);
            coordinate(y);
        }
    }

    /**
     * A rectangle of cells: exactly these cells.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param rect the cells
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Rect(@NotNull CellRect rect) implements Mark {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code rect} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Rect {
            Objects.requireNonNull(rect, "rect");
        }

        /**
         * Returns the kind.
         *
         * @return {@code rect}
         */
        @NotNull
        @Override
        public String kind() {
            return "rect";
        }

        /**
         * Counts no points.
         *
         * @return 0
         */
        @Override
        public int pointCount() {
            return 0;
        }
    }

    /**
     * Single cells, one by one.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param cells the cells, at least one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Cells(@NotNull @Unmodifiable List<CellPoint> cells) implements Mark {

        /**
         * Validates and copies the cells.
         *
         * @throws NullPointerException     if {@code cells} is or holds {@code null}
         * @throws IllegalArgumentException if there is no cell
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Cells {
            cells = List.copyOf(cells);
            if (cells.isEmpty()) {
                throw new IllegalArgumentException("A mark of cells has at least one cell");
            }
        }

        /**
         * Returns the kind.
         *
         * @return {@code cells}
         */
        @NotNull
        @Override
        public String kind() {
            return "cells";
        }

        /**
         * Counts no points.
         *
         * @return 0
         */
        @Override
        public int pointCount() {
            return 0;
        }
    }

    /**
     * A pin at one point.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param at the point
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Pin(@NotNull At at) implements Mark {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code at} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Pin {
            Objects.requireNonNull(at, "at");
        }

        /**
         * Returns the kind.
         *
         * @return {@code pin}
         */
        @NotNull
        @Override
        public String kind() {
            return "pin";
        }

        /**
         * Counts one point.
         *
         * @return 1
         */
        @Override
        public int pointCount() {
            return 1;
        }
    }

    /**
     * A closed outline drawn around an area.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param points the outline's corners, at least three
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Lasso(@NotNull @Unmodifiable List<At> points) implements Mark {

        /**
         * Validates and copies the points.
         *
         * @throws NullPointerException     if {@code points} is or holds {@code null}
         * @throws IllegalArgumentException if there are fewer than three points
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Lasso {
            points = List.copyOf(points);
            if (points.size() < 3) {
                throw new IllegalArgumentException("A lasso has at least three points, not " + points.size());
            }
        }

        /**
         * Returns the kind.
         *
         * @return {@code lasso}
         */
        @NotNull
        @Override
        public String kind() {
            return "lasso";
        }

        /**
         * Counts the outline's points.
         *
         * @return the number of points
         */
        @Override
        public int pointCount() {
            return this.points.size();
        }
    }

    /**
     * An arrow from one point to another, such as "move this here".
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param from where it starts
     * @param to   where it points
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Arrow(@NotNull At from, @NotNull At to) implements Mark {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Arrow {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }

        /**
         * Returns the kind.
         *
         * @return {@code arrow}
         */
        @NotNull
        @Override
        public String kind() {
            return "arrow";
        }

        /**
         * Counts two points.
         *
         * @return 2
         */
        @Override
        public int pointCount() {
            return 2;
        }
    }

    /**
     * A freehand stroke.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param points the stroke's points in the order drawn, at least one
     * @param color  its color as {@code #rrggbb}
     * @param width  its width in screen pixels, from 1 to 64
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sketch(@NotNull @Unmodifiable List<At> points, @NotNull String color, double width) implements Mark {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException     if a component is or holds {@code null}
         * @throws IllegalArgumentException if there is no point, the color is no {@code #rrggbb} or the width is out
         *                                  of range
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Sketch {
            points = List.copyOf(points);
            Objects.requireNonNull(color, "color");
            if (points.isEmpty()) {
                throw new IllegalArgumentException("A sketch has at least one point");
            }
            if (!COLOR.matcher(color).matches()) {
                throw new IllegalArgumentException("A sketch's color is #rrggbb, not " + color);
            }
            if (!(width >= 1 && width <= 64)) {
                throw new IllegalArgumentException("A sketch's width is 1 to 64 pixels, not " + width);
            }
        }

        /**
         * Returns the kind.
         *
         * @return {@code sketch}
         */
        @NotNull
        @Override
        public String kind() {
            return "sketch";
        }

        /**
         * Counts the stroke's points.
         *
         * @return the number of points
         */
        @Override
        public int pointCount() {
            return this.points.size();
        }
    }

    /**
     * The view a map was seen in.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param x        the world x in the middle of the view
     * @param y        the world y in the middle of the view
     * @param zoom     screen pixels per world pixel, above 0 and at most 64
     * @param variants the chosen value per variant dimension, in the order given
     * @param layers   the ids of the layers that showed, or empty when the view did not say
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record View(double x,
                       double y,
                       double zoom,
                       @NotNull @Unmodifiable Map<String, String> variants,
                       @NotNull @Unmodifiable List<String> layers) {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException     if a component is or holds {@code null}
         * @throws IllegalArgumentException if a coordinate, the zoom, a text or a count is out of range
         */
        @SuppressWarnings("RequireJavadocComplete")
        public View {
            coordinate(x);
            coordinate(y);
            if (!(zoom > 0 && zoom <= 64)) {
                throw new IllegalArgumentException("A view's zoom is above 0 and at most 64, not " + zoom);
            }
            variants = Collections.unmodifiableMap(new LinkedHashMap<>(variants));
            layers = List.copyOf(layers);
            if (variants.size() > MAX_VARIANTS || layers.size() > MAX_LAYERS) {
                throw new IllegalArgumentException("A view names at most " + MAX_VARIANTS + " variants and "
                        + MAX_LAYERS + " layers");
            }
            variants.forEach((dimension, value) -> {
                text(dimension, "variant dimension");
                text(value, "variant value");
            });
            layers.forEach(id -> text(id, "layer"));
        }
    }

    /**
     * Reads and writes the stored form, refusing what breaks the rules with a message that names the field.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RegionCodec implements Codec<CommentRegion> {

        /**
         * Builds the stored form.
         */
        @NotNull
        private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

        /**
         * Creates the codec.
         */
        RegionCodec() {
        }

        /**
         * Writes a region.
         *
         * @param <T>    the data representation
         * @param input  the region
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the stored form
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final CommentRegion input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            final ObjectNode out = NODES.objectNode();
            final ArrayNode marks = out.putArray("marks");
            for (final Mark mark : input.marks()) {
                final ObjectNode node = marks.addObject().put("kind", mark.kind());
                switch (mark) {
                    case final Rect rect -> node.put("x", rect.rect().x()).put("y", rect.rect().y())
                            .put("width", rect.rect().width()).put("height", rect.rect().height());
                    case final Cells cells -> {
                        final ArrayNode list = node.putArray("cells");
                        cells.cells().forEach(cell -> list.addArray().add(cell.x()).add(cell.y()));
                    }
                    case final Pin pin -> node.set("at", point(pin.at()));
                    case final Lasso lasso -> node.set("points", points(lasso.points()));
                    case final Arrow arrow -> node.set("from", point(arrow.from())).set("to", point(arrow.to()));
                    case final Sketch sketch -> node.set("points", points(sketch.points()))
                            .put("color", sketch.color()).put("width", sketch.width());
                    default -> {
                        return DataResult.error("A region holds a mark of the unknown kind " + mark.kind());
                    }
                }
            }
            input.layer().ifPresent(layer -> out.put("layer", layer));
            input.bounds().ifPresent(bounds -> out.putObject("bounds").put("x", bounds.x()).put("y", bounds.y())
                    .put("width", bounds.width()).put("height", bounds.height()));
            input.view().ifPresent(view -> {
                final ObjectNode node = out.putObject("view").put("x", view.x()).put("y", view.y())
                        .put("zoom", view.zoom());
                final ObjectNode variants = node.putObject("variants");
                view.variants().forEach(variants::put);
                final ArrayNode layers = node.putArray("layers");
                view.layers().forEach(layers::add);
            });
            return DataResult.success(ops.convertTo(JsonNodeOps.INSTANCE, out));
        }

        /**
         * Reads a region.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored form
         * @return the region paired with the representation's empty value, or an error that names the field
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<CommentRegion, T>> decode(@NotNull final DynamicOps<T> ops,
                                                            @NotNull final T input) {
            final JsonNode node = JsonNodeOps.INSTANCE.convertTo(ops, input);
            try {
                return DataResult.success(Pair.of(read(node), ops.empty()));
            } catch (final IllegalArgumentException refused) {
                return DataResult.error(String.valueOf(refused.getMessage()));
            }
        }

        /**
         * Reads a region from its stored form.
         *
         * @param node the stored form
         * @return the region
         * @throws IllegalArgumentException if it breaks a rule
         */
        @NotNull
        private static CommentRegion read(@NotNull final JsonNode node) {
            if (!node.isObject()) {
                throw new IllegalArgumentException("A region is a map with the field marks");
            }
            final JsonNode list = node.path("marks");
            if (!list.isArray()) {
                throw new IllegalArgumentException("A region needs marks, a list");
            }
            final List<Mark> marks = new ArrayList<>();
            for (final JsonNode mark : list) {
                if (marks.size() >= MAX_MARKS) {
                    throw new IllegalArgumentException("A region has at most " + MAX_MARKS + " marks");
                }
                marks.add(mark(mark));
            }
            final JsonNode layer = node.path("layer");
            final JsonNode bounds = node.path("bounds");
            final JsonNode view = node.path("view");
            return new CommentRegion(marks, layer.isMissingNode() || layer.isNull() ? Optional.empty()
                    : Optional.of(string(layer, "layer")), bounds.isMissingNode() || bounds.isNull()
                    ? Optional.empty() : Optional.of(rect(bounds, "bounds")), view.isMissingNode() || view.isNull()
                    ? Optional.empty() : Optional.of(view(view)));
        }

        /**
         * Reads a mark.
         *
         * @param node the stored mark
         * @return the mark
         * @throws IllegalArgumentException if it breaks a rule
         */
        @NotNull
        private static Mark mark(@NotNull final JsonNode node) {
            final String kind = string(node.path("kind"), "kind of a mark");
            return switch (kind) {
                case "rect" -> new Rect(rect(node, "rect"));
                case "cells" -> {
                    final JsonNode cells = node.path("cells");
                    if (!cells.isArray() || cells.size() > MAX_CELLS) {
                        throw new IllegalArgumentException("A mark of cells needs cells, a list of at most "
                                + MAX_CELLS + " [column, row]");
                    }
                    final List<CellPoint> read = new ArrayList<>(cells.size());
                    for (final JsonNode cell : cells) {
                        if (!cell.isArray() || cell.size() != 2 || !cell.get(0).isIntegralNumber()
                                || !cell.get(1).isIntegralNumber() || !cell.get(0).canConvertToInt()
                                || !cell.get(1).canConvertToInt()) {
                            throw new IllegalArgumentException("A cell is [column, row], two whole numbers");
                        }
                        read.add(new CellPoint(cell.get(0).intValue(), cell.get(1).intValue()));
                    }
                    yield new Cells(read);
                }
                case "pin" -> new Pin(point(node.path("at"), "at"));
                case "lasso" -> new Lasso(points(node.path("points")));
                case "arrow" -> new Arrow(point(node.path("from"), "from"), point(node.path("to"), "to"));
                case "sketch" -> {
                    final JsonNode width = node.path("width");
                    if (!width.isNumber()) {
                        throw new IllegalArgumentException("A sketch needs width, a number of pixels");
                    }
                    yield new Sketch(points(node.path("points")), string(node.path("color"), "color"),
                            width.doubleValue());
                }
                default -> throw new IllegalArgumentException("A mark is rect, cells, pin, lasso, arrow or sketch, "
                        + "not " + kind);
            };
        }

        /**
         * Reads a view.
         *
         * @param node the stored view
         * @return the view
         * @throws IllegalArgumentException if it breaks a rule
         */
        @NotNull
        private static View view(@NotNull final JsonNode node) {
            final Map<String, String> variants = new LinkedHashMap<>();
            final JsonNode stored = node.path("variants");
            if (!stored.isMissingNode() && !stored.isNull()) {
                if (!stored.isObject() || stored.size() > MAX_VARIANTS) {
                    throw new IllegalArgumentException("A view's variants are a map of at most " + MAX_VARIANTS
                            + " texts");
                }
                for (final Map.Entry<String, JsonNode> entry : stored.properties()) {
                    variants.put(entry.getKey(), string(entry.getValue(), "variant " + entry.getKey()));
                }
            }
            final List<String> layers = new ArrayList<>();
            final JsonNode shown = node.path("layers");
            if (!shown.isMissingNode() && !shown.isNull()) {
                if (!shown.isArray() || shown.size() > MAX_LAYERS) {
                    throw new IllegalArgumentException("A view's layers are a list of at most " + MAX_LAYERS
                            + " ids");
                }
                shown.forEach(id -> layers.add(string(id, "layer of the view")));
            }
            return new View(number(node.path("x"), "x of the view"), number(node.path("y"), "y of the view"),
                    number(node.path("zoom"), "zoom of the view"), variants, layers);
        }

        /**
         * Reads a rectangle of cells.
         *
         * @param node  the map holding {@code x}, {@code y}, {@code width} and {@code height}
         * @param field the field, for the message
         * @return the rectangle
         * @throws IllegalArgumentException if a value is missing or no whole number
         */
        @NotNull
        private static CellRect rect(@NotNull final JsonNode node, @NotNull final String field) {
            for (final String name : List.of("x", "y", "width", "height")) {
                final JsonNode value = node.path(name);
                if (!value.isIntegralNumber() || !value.canConvertToInt()) {
                    throw new IllegalArgumentException("The " + field + " needs " + name + ", a whole number");
                }
            }
            return new CellRect(node.path("x").intValue(), node.path("y").intValue(), node.path("width").intValue(),
                    node.path("height").intValue());
        }

        /**
         * Reads a list of points.
         *
         * @param node the stored list
         * @return the points
         * @throws IllegalArgumentException if it is no list of points or longer than {@value #MAX_POINTS}
         */
        @NotNull
        private static List<At> points(@NotNull final JsonNode node) {
            if (!node.isArray() || node.size() > MAX_POINTS) {
                throw new IllegalArgumentException("The points are a list of at most " + MAX_POINTS + " [x, y]");
            }
            final List<At> points = new ArrayList<>(node.size());
            for (final JsonNode point : node) {
                points.add(point(point, "point"));
            }
            return points;
        }

        /**
         * Reads a point.
         *
         * @param node  the stored point
         * @param field the field, for the message
         * @return the point
         * @throws IllegalArgumentException if it is no pair of numbers
         */
        @NotNull
        private static At point(@NotNull final JsonNode node, @NotNull final String field) {
            if (!node.isArray() || node.size() != 2 || !node.get(0).isNumber() || !node.get(1).isNumber()) {
                throw new IllegalArgumentException("The " + field + " is [x, y], two numbers");
            }
            return new At(node.get(0).doubleValue(), node.get(1).doubleValue());
        }

        /**
         * Reads a number.
         *
         * @param node  the stored value
         * @param field the field, for the message
         * @return the number
         * @throws IllegalArgumentException if it is no number
         */
        private static double number(@NotNull final JsonNode node, @NotNull final String field) {
            if (!node.isNumber()) {
                throw new IllegalArgumentException("The " + field + " is a number");
            }
            return node.doubleValue();
        }

        /**
         * Reads a text.
         *
         * @param node  the stored value
         * @param field the field, for the message
         * @return the text
         * @throws IllegalArgumentException if it is no text
         */
        @NotNull
        private static String string(@NotNull final JsonNode node, @NotNull final String field) {
            if (!node.isString()) {
                throw new IllegalArgumentException("The " + field + " is a text");
            }
            return Objects.requireNonNull(node.stringValue());
        }

        /**
         * Writes a point.
         *
         * @param at the point
         * @return {@code [x, y]}
         */
        @NotNull
        private static ArrayNode point(@NotNull final At at) {
            return NODES.arrayNode().add(at.x()).add(at.y());
        }

        /**
         * Writes a list of points.
         *
         * @param points the points
         * @return the list
         */
        @NotNull
        private static ArrayNode points(@NotNull final List<At> points) {
            final ArrayNode out = NODES.arrayNode();
            points.forEach(at -> out.add(point(at)));
            return out;
        }
    }

    /**
     * Returns a region's mark of a kind, for readers that look for one kind.
     *
     * @param <M>  the mark's type
     * @param type the mark's type
     * @return the first mark of that type, if any
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public <M extends Mark> Optional<M> first(@NotNull final Class<M> type) {
        Objects.requireNonNull(type, "type");
        return this.marks.stream().filter(type::isInstance).map(type::cast).findFirst();
    }

    /**
     * Returns the region with a layer and without one.
     *
     * @param id the layer's id, or {@code null} for none
     * @return the copy
     */
    @NotNull
    public CommentRegion withLayer(@Nullable final String id) {
        return new CommentRegion(this.marks, Optional.ofNullable(id), this.bounds, this.view);
    }
}
