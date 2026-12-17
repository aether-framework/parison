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
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * No map at all: no place is known and nobody can walk.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NoGround implements Ground {

    /**
     * Creates it.
     */
    NoGround() {
    }

    /**
     * Tells whether there is a map.
     *
     * @param map the map
     * @return {@code false}
     */
    @Override
    public boolean knows(@NotNull final DocumentRef map) {
        return false;
    }

    /**
     * Tells that nothing is known of any map.
     *
     * @param map the map
     * @return {@code false}
     */
    @Override
    public boolean isMeasured(@NotNull final DocumentRef map) {
        return false;
    }

    /**
     * Returns where a place is on its map.
     *
     * @param spot the place
     * @return empty
     */
    @NotNull
    @Override
    public Optional<Position> position(@NotNull final Spot spot) {
        return Optional.empty();
    }

    /**
     * Returns the way somebody walks.
     *
     * @param from    the start
     * @param to      the goal
     * @param variant which variant of the map they walk on
     * @return no way
     */
    @NotNull
    @Override
    public Way way(@NotNull final Position from, @NotNull final Position to, @NotNull final VariantValues variant) {
        return new Way(false, List.of(), 0, Optional.empty());
    }

    /**
     * Tells whether somebody can stand on a cell.
     *
     * @param map     the map
     * @param cellX   the column
     * @param cellY   the row
     * @param variant which variant of the map they stand on
     * @return {@code false}
     */
    @Override
    public boolean isFree(@NotNull final DocumentRef map, final int cellX, final int cellY,
                          @NotNull final VariantValues variant) {
        return false;
    }

    /**
     * Returns how fast people walk where a scene does not say it.
     *
     * @param map the map they walk on
     * @return 1 pixel per second, as no map says what suits it
     */
    @Override
    public double usualPace(@NotNull final DocumentRef map) {
        return 1;
    }
}
