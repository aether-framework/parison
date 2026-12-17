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

package de.splatgames.parison.cutscene.replay.fold;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Finds the places a scene names at one of its moments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Places {

    /**
     * The cells beside a cell, in the order they are tried: in front of the person first.
     */
    @NotNull
    private static final List<Point> BESIDE = List.of(new Point(0, 1), new Point(1, 0), new Point(-1, 0),
            new Point(0, -1));

    /**
     * Not instantiable.
     */
    private Places() {
    }

    /**
     * Returns the map a place lies on, whether anybody knows it or not.
     *
     * @param spot the place
     * @return the map, or empty for a place near somebody
     * @throws NullPointerException if {@code spot} is {@code null}
     */
    @NotNull
    public static Optional<DocumentRef> map(@NotNull final Spot spot) {
        return spot.as(Spot.PLACE).map(place -> place.map()).or(() -> spot.as(Spot.CELL).map(Spot.Cell::map))
                .or(() -> spot.as(Spot.FREE).map(Spot.Free::map));
    }

    /**
     * Turns a place near somebody into the cell it means now.
     *
     * @param setting the scene and what it is played on
     * @param spot    the place
     * @param moment  the moment
     * @return the place itself, or the cell beside the person; empty when nobody knows where the person is
     */
    @NotNull
    public static Optional<Spot> resolve(@NotNull final SceneSetting setting, @NotNull final Spot spot,
                                         @NotNull final SceneMoment moment) {
        if (spot.as(Spot.NEAR).isEmpty()) {
            return Optional.of(spot);
        }
        final Spot.Near near = spot.as(Spot.NEAR).get();
        final Optional<Ground.Position> person = moment.person(near.who()).spot().flatMap(setting.ground()::position);
        if (person.isEmpty()) {
            return Optional.empty();
        }
        final Ground.Position at = person.get();
        final Point side = near.direction().orElseGet(() -> {
            final VariantValues variant = variant(setting, moment);
            return BESIDE.stream().filter(beside -> setting.ground().isFree(at.map(), at.cellX() + (int) beside.x(),
                    at.cellY() + (int) beside.y(), variant)).findFirst().orElse(BESIDE.getFirst());
        });
        return Optional.of(Spot.cell(at.map(), at.cellX() + (int) Math.round(side.x()),
                at.cellY() + (int) Math.round(side.y())));
    }

    /**
     * Tells whether everybody knows where a spot is.
     *
     * @param spot   the spot
     * @param moment the moment
     * @return whether it is near nobody, or near somebody whose place is sure
     */
    public static boolean isSure(@NotNull final Spot spot, @NotNull final SceneMoment moment) {
        return spot.as(Spot.NEAR).map(near -> moment.isSure(Thing.person(near.who()))).orElse(true);
    }

    /**
     * Returns the direction from one place to another.
     *
     * @param setting the scene and what it is played on
     * @param from    the place somebody stands at
     * @param to      the place they look at, resolved
     * @return the direction, or empty when the places are the same, on two maps or not known
     */
    @NotNull
    static Optional<Facing> facing(@NotNull final SceneSetting setting, @NotNull final Spot from,
                                   @NotNull final Spot to) {
        final Optional<Ground.Position> start = setting.ground().position(from);
        final Optional<Ground.Position> goal = setting.ground().position(to);
        if (start.isEmpty() || goal.isEmpty() || !start.get().map().equals(goal.get().map())) {
            return Optional.empty();
        }
        final double right = goal.get().point().x() - start.get().point().x();
        final double down = goal.get().point().y() - start.get().point().y();
        if (right == 0 && down == 0) {
            return Optional.empty();
        }
        return Optional.of(Math.abs(right) > Math.abs(down) ? right > 0 ? Facing.EAST : Facing.WEST
                : down > 0 ? Facing.SOUTH : Facing.NORTH);
    }

    /**
     * Returns the variant of the maps at a moment.
     *
     * @param setting the scene and what it is played on
     * @param moment  the moment
     * @return what the world says, and what a memory says on top
     */
    @NotNull
    public static VariantValues variant(@NotNull final SceneSetting setting, @NotNull final SceneMoment moment) {
        final Map<String, String> values = new LinkedHashMap<>(setting.world()
                .variantValues(moment.world().situation()).values());
        values.putAll(moment.variant().values());
        return VariantValues.of(values);
    }
}
