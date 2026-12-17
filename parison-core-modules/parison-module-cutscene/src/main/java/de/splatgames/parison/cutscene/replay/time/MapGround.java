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

package de.splatgames.parison.cutscene.replay.time;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.TooLargeException;
import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapSummary;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The maps of the project as a scene walks on them.
 *
 * <p>It answers for one scene and remembers what it found, so that the same way is only looked for once. A map the
 * person may not see is like one that does not exist.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapGround implements Ground {

    /**
     * How many cells people walk in a second where a scene does not say it.
     */
    public static final double USUAL_CELLS_PER_SECOND = 4;

    /**
     * In how many looks one scene may show its maps.
     */
    private static final int MAX_LOOKS = 32;

    /**
     * How many cells may be kept of all maps and looks together, which is eight of the largest maps.
     */
    private static final long MAX_CELLS = 8L * Maps.MAX_REGION_CELLS;

    /**
     * The maps.
     */
    @NotNull
    private final Maps maps;

    /**
     * The maps that were asked for.
     */
    @NotNull
    private final Map<DocumentRef, Optional<MapSummary>> summaries = new HashMap<>();

    /**
     * The named places that were asked for.
     */
    @NotNull
    private final Map<LocationRef, Optional<Location>> places = new HashMap<>();

    /**
     * The ways that were asked for.
     */
    @NotNull
    private final Map<Walk, Way> ways = new HashMap<>();

    /**
     * Where somebody can stand, by the map and its variant.
     */
    @NotNull
    private final Map<Walkability, Regions> read = new HashMap<>();

    /**
     * The parts of the maps between which nobody can walk.
     */
    @NotNull
    private final Map<Shown, Optional<Regions>> regions = new HashMap<>();

    /**
     * What was found on maps that cannot be read whole.
     */
    @NotNull
    private final Map<Shown, Searches> searches = new HashMap<>();

    /**
     * How many cells were read.
     */
    private long cells;

    /**
     * Creates a ground.
     *
     * @param maps the maps
     * @throws NullPointerException if {@code maps} is {@code null}
     */
    public MapGround(@NotNull final Maps maps) {
        this.maps = Objects.requireNonNull(maps, "maps");
    }

    /**
     * Tells whether there is a map.
     *
     * @param map the map
     * @return whether it is there and may be seen
     */
    @Override
    public boolean knows(@NotNull final DocumentRef map) {
        return summary(map).isPresent();
    }

    /**
     * Tells whether the cells of a map lie straight or as diamonds. Others have no points here yet.
     *
     * @param map the map
     * @return whether places on it can be measured
     */
    @Override
    public boolean isMeasured(@NotNull final DocumentRef map) {
        return summary(map).flatMap(Grid::of).isPresent();
    }

    /**
     * Returns where a place is on its map.
     *
     * @param spot the place, not one near somebody
     * @return the position, in the middle of its cell unless the place is told in pixels
     */
    @NotNull
    @Override
    public Optional<Position> position(@NotNull final Spot spot) {
        final Optional<LocationRef> place = spot.as(Spot.PLACE);
        if (place.isPresent()) {
            return this.places.computeIfAbsent(place.get(), this.maps::location)
                    .flatMap(at -> cell(place.get().map(), at.cell().x(), at.cell().y()));
        }
        final Optional<Spot.Cell> cell = spot.as(Spot.CELL);
        if (cell.isPresent()) {
            return cell(cell.get().map(), cell.get().x(), cell.get().y());
        }
        return spot.as(Spot.FREE).flatMap(at -> summary(at.map()).flatMap(map -> Grid.of(map))
                .map(grid -> grid.cell(at.x(), at.y()))
                .map(in -> new Position(at.map(), new Point(at.x(), at.y()), in.x(), in.y())));
    }

    /**
     * Returns the position in the middle of a cell.
     *
     * @param map the map
     * @param x   the column
     * @param y   the row
     * @return the position, or empty when the map is gone
     */
    @NotNull
    private Optional<Position> cell(@NotNull final DocumentRef map, final int x, final int y) {
        return summary(map).flatMap(Grid::of).map(grid -> new Position(map, grid.middle(x, y), x, y));
    }

    /**
     * Returns a map.
     *
     * @param map its document
     * @return what is known of it, or empty when it is gone or may not be seen
     */
    @NotNull
    private Optional<MapSummary> summary(@NotNull final DocumentRef map) {
        return this.summaries.computeIfAbsent(map, ref -> this.maps.map(ref.id()));
    }

    /**
     * Returns the way somebody walks.
     *
     * @param from    the start
     * @param to      the goal
     * @param variant which variant of the map they walk on
     * @return the way along the middles of the cells, with only the points where it bends
     */
    @NotNull
    @Override
    public Way way(@NotNull final Position from, @NotNull final Position to, @NotNull final VariantValues variant) {
        return this.ways.computeIfAbsent(new Walk(from, to, variant), this::find);
    }

    /**
     * Looks for a way.
     *
     * @param walk where from and where to
     * @return the way
     */
    @NotNull
    private Way find(@NotNull final Walk walk) {
        final Position from = walk.from();
        final Position to = walk.to();
        final Optional<Grid> grid = summary(from.map()).flatMap(Grid::of);
        if (grid.isEmpty() || !from.map().equals(to.map())) {
            return new Way(false, List.of(), 0, Optional.empty());
        }
        final Shown shown = new Shown(from.map(), walk.variant());
        final Optional<Regions> regions = regions(shown);
        if (regions.isPresent() && !regions.get().isConnected(from.cellX(), from.cellY(), to.cellX(), to.cellY())) {
            return new Way(false, List.of(), 0, regions.get()
                    .nearest(from.cellX(), from.cellY(), to.cellX(), to.cellY())
                    .map(near -> grid.get().middle(near.x(), near.y())));
        }
        final CellPoint start = new CellPoint(from.cellX(), from.cellY());
        final CellPoint goal = new CellPoint(to.cellX(), to.cellY());
        final Searches searches = this.searches.computeIfAbsent(shown, map -> new Searches());
        final Optional<Boolean> known = regions.isPresent() ? Optional.of(true) : searches.known(start, goal);
        if (!known.orElse(!searches.isOver())) {
            // Either no way is known to be there, or nobody looks for one any more.
            return new Way(false, List.of(), 0, Optional.empty(), known.isPresent());
        }
        final Optional<Route> route = this.maps.route(from.map().id(), start, goal, Walker.PERSON, walk.variant());
        searches.note(start, goal, route.isPresent());
        if (route.isEmpty()) {
            return new Way(false, List.of(), 0, Optional.empty(), known.isEmpty());
        }
        final List<Point> points = new ArrayList<>();
        points.add(from.point());
        final List<CellPoint> cells = route.get().cells();
        for (int i = 1; i < cells.size() - 1; i++) {
            final CellPoint before = cells.get(i - 1);
            final CellPoint here = cells.get(i);
            final CellPoint next = cells.get(i + 1);
            if (next.x() - here.x() != here.x() - before.x() || next.y() - here.y() != here.y() - before.y()) {
                points.add(grid.get().middle(here.x(), here.y()));
            }
        }
        if (!to.point().equals(from.point())) {
            points.add(to.point());
        }
        double length = 0;
        for (int i = 1; i < points.size(); i++) {
            length += Math.hypot(points.get(i).x() - points.get(i - 1).x(), points.get(i).y() - points.get(i - 1).y());
        }
        return new Way(true, points, length, Optional.empty());
    }

    /**
     * Tells whether somebody can stand on a cell.
     *
     * @param map     the map
     * @param cellX   the column
     * @param cellY   the row
     * @param variant which variant of the map they stand on
     * @return whether the cell is on the map and nothing is in the way
     */
    @Override
    public boolean isFree(@NotNull final DocumentRef map, final int cellX, final int cellY,
                          @NotNull final VariantValues variant) {
        return regions(new Shown(map, variant)).filter(regions -> regions.isFree(cellX, cellY)).isPresent();
    }

    /**
     * Returns the parts of a map in one look.
     *
     * @param shown the map and its look
     * @return the parts, or empty when the map cannot be read whole
     * @throws TooLargeException if the scene shows too many looks, or maps that are too large together
     */
    @NotNull
    private Optional<Regions> regions(@NotNull final Shown shown) {
        final Optional<Regions> known = this.regions.get(shown);
        if (known != null) {
            return known;
        }
        if (this.regions.size() >= MAX_LOOKS) {
            throw new TooLargeException("This scene shows its maps in more than " + MAX_LOOKS
                    + " looks. Up to " + MAX_LOOKS + " can be timed at once; split it into several scenes");
        }
        final Optional<Regions> read = this.maps.walkability(shown.map().id(), Walker.PERSON, shown.variant())
                .map(this::read);
        this.regions.put(shown, read);
        return read;
    }

    /**
     * Returns the parts of a map. Looks in which one can walk in the same places share them.
     *
     * @param walkable where one can walk
     * @return the parts
     * @throws TooLargeException if too much of other maps was read already
     */
    @NotNull
    private Regions read(@NotNull final Walkability walkable) {
        final Regions known = this.read.get(walkable);
        if (known != null) {
            return known;
        }
        this.cells += (long) walkable.area().width() * walkable.area().height();
        if (this.cells > MAX_CELLS) {
            throw new TooLargeException("The maps of this scene are too large to be looked at in all the looks it "
                    + "shows them in. Split it into several scenes, or show fewer looks");
        }
        final Regions regions = new Regions(walkable);
        this.read.put(walkable, regions);
        return regions;
    }

    /**
     * Returns how fast people walk where a scene does not say it.
     *
     * @param map the map they walk on
     * @return {@link #USUAL_CELLS_PER_SECOND} as pixels of the map
     */
    @Override
    public double usualPace(@NotNull final DocumentRef map) {
        return USUAL_CELLS_PER_SECOND * summary(map).map(MapSummary::tileWidth).orElse(1);
    }

    /**
     * A way somebody asked for.
     *
     * @param from    the start
     * @param to      the goal
     * @param variant the variant of the map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Walk(@NotNull Position from, @NotNull Position to, @NotNull VariantValues variant) {
    }

    /**
     * A map in one of its variants.
     *
     * @param map     the map
     * @param variant the variant
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Shown(@NotNull DocumentRef map, @NotNull VariantValues variant) {
    }

    /**
     * How the cells of a map lie.
     *
     * @param diamond whether the cells are diamonds, with the first one at the top
     * @param width   the width of a cell in pixels
     * @param height  the height of a cell in pixels
     * @param left    how far the middle of the first column lies from the left, for diamonds
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Grid(boolean diamond, double width, double height, double left) {

        /**
         * Returns how the cells of a map lie.
         *
         * @param map the map
         * @return the cells, or empty for a map whose cells lie in a way nothing is measured on
         */
        @NotNull
        private static Optional<Grid> of(@NotNull final MapSummary map) {
            return switch (map.orientation()) {
                case "orthogonal" -> Optional.of(new Grid(false, map.tileWidth(), map.tileHeight(), 0));
                case "isometric" -> Optional.of(new Grid(true, map.tileWidth(), map.tileHeight(),
                        map.height() * map.tileWidth() / 2.0));
                default -> Optional.empty();
            };
        }

        /**
         * Returns the middle of a cell.
         *
         * @param x the column
         * @param y the row
         * @return the point in pixels of the map
         */
        @NotNull
        private Point middle(final int x, final int y) {
            return this.diamond ? new Point((x - y) * this.width / 2 + this.left, (x + y + 1) * this.height / 2)
                    : new Point((x + 0.5) * this.width, (y + 0.5) * this.height);
        }

        /**
         * Returns the cell a point lies in.
         *
         * @param x the point's distance from the left in pixels
         * @param y the point's distance from the top in pixels
         * @return the cell
         */
        @NotNull
        private CellPoint cell(final double x, final double y) {
            if (!this.diamond) {
                return new CellPoint((int) Math.floor(x / this.width), (int) Math.floor(y / this.height));
            }
            final double across = (x - this.left) / this.width;
            final double down = y / this.height;
            return new CellPoint((int) Math.floor(down + across), (int) Math.floor(down - across));
        }
    }
}
