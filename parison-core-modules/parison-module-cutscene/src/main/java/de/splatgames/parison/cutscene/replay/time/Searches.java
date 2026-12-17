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

import de.splatgames.parison.map.api.geometry.CellPoint;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What is known about a map that is too large to be read whole: which cells a way was found between, and between which
 * there is none.
 *
 * <p>A search that finds nothing has looked at everything somebody can reach. After a few of them nobody searches any
 * more, unless there is sure to be a way.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Searches {

    /**
     * How many searches may find nothing on one map.
     */
    private static final int MAX_IN_VAIN = 4;

    /**
     * Another cell that a way leads to, for each cell but one of those that belong together.
     */
    @NotNull
    private final Map<CellPoint, CellPoint> joined = new HashMap<>();

    /**
     * The cells between which no way was found.
     */
    @NotNull
    private final List<List<CellPoint>> apart = new ArrayList<>();

    /**
     * Creates an empty memory.
     */
    Searches() {
    }

    /**
     * Returns what is known about a way without a search.
     *
     * @param from the start
     * @param to   the goal
     * @return whether there is one, or empty when nobody knows
     */
    @NotNull
    Optional<Boolean> known(@NotNull final CellPoint from, @NotNull final CellPoint to) {
        final CellPoint start = root(from);
        final CellPoint goal = root(to);
        if (start.equals(goal)) {
            return Optional.of(true);
        }
        return this.apart.stream().map(pair -> pair.stream().map(this::root).toList())
                .filter(pair -> pair.contains(start) && pair.contains(goal)).findFirst().map(pair -> false);
    }

    /**
     * Tells whether one more search that may find nothing is too much.
     *
     * @return whether enough found nothing
     */
    boolean isOver() {
        return this.apart.size() >= MAX_IN_VAIN;
    }

    /**
     * Notes what a search found.
     *
     * @param from the start
     * @param to   the goal
     * @param open whether there is a way
     */
    void note(@NotNull final CellPoint from, @NotNull final CellPoint to, final boolean open) {
        if (!open) {
            this.apart.add(List.of(from, to));
        } else if (!root(from).equals(root(to))) {
            this.joined.put(root(from), root(to));
        }
    }

    /**
     * Returns the cell that stands for all that belong together with one.
     *
     * @param cell the cell
     * @return the cell for all of them
     */
    @NotNull
    private CellPoint root(@NotNull final CellPoint cell) {
        CellPoint root = cell;
        for (CellPoint next = this.joined.get(root); next != null; next = this.joined.get(root)) {
            root = next;
        }
        return root;
    }
}
