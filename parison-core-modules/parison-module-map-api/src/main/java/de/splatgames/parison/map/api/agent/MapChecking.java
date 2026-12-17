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

package de.splatgames.parison.map.api.agent;

import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Optional;

/**
 * The inputs and outputs of the Map module's checking tools, {@link MapAgent#PROBLEMS_LIST} and
 * {@link MapAgent#ROUTE_FIND}, and the arguments of its prompt {@link MapAgent#CHECK_MAP}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapChecking {

    /**
     * The most cells of a route an answer lists.
     */
    public static final int MAX_ROUTE_SHOWN = 2000;

    /**
     * Prevents instantiation; the class only holds records.
     */
    private MapChecking() {
    }

    /**
     * The input of {@link MapAgent#PROBLEMS_LIST}.
     *
     * @param map   the map's id
     * @param limit the most problems to return
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ListProblems(@ToolField("Id of the map") String map,
                               @ToolField(value = "The most problems to return", min = 1, max = 500,
                                       example = "100") int limit) {
    }

    /**
     * The output of {@link MapAgent#PROBLEMS_LIST}.
     *
     * @param problems the problems, errors first
     * @param more     whether the map has more problems than the limit let through
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ProblemsFound(@ToolField("The problems, errors first") List<Problem> problems,
                                @ToolField("Whether the map has more problems than the limit let through")
                                boolean more) {

        /**
         * One problem.
         *
         * @param severity how bad it is
         * @param code     what is wrong, such as {@code unknown-tile}
         * @param message  the explanation people read, in English
         * @param layer    the layer it is on; empty for the map as a whole
         * @param object   the object it is about; empty for none
         * @param column   the column of the cell it is at; empty for none
         * @param row      the row of the cell it is at; empty for none
         * @param source   the module whose check reported it
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record Problem(@ToolField("How bad it is") MapProblem.Severity severity,
                              @ToolField("What is wrong, as a code") String code,
                              @ToolField("The explanation people read") String message,
                              @ToolField("Id of the layer it is on; absent for the map as a whole")
                              Optional<String> layer,
                              @ToolField("Stable id of the object it is about") Optional<String> object,
                              @ToolField("Column of the cell it is at") Optional<Integer> column,
                              @ToolField("Row of the cell it is at") Optional<Integer> row,
                              @ToolField("Id of the module whose check reported it") String source) {
        }
    }

    /**
     * The input of {@link MapAgent#ROUTE_FIND}.
     *
     * @param map       the map's id
     * @param from      the cell to start at
     * @param to        the cell to reach
     * @param walker    who walks, such as {@code person}; modules may make cells walkable for some walkers only
     * @param diagonals whether the walker steps diagonally
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record FindRoute(@ToolField("Id of the map") String map,
                            @ToolField("The cell to start at") Cell from,
                            @ToolField("The cell to reach") Cell to,
                            @ToolField(value = "Who walks; absent for a person", maxLength = 64,
                                    example = "person") Optional<String> walker,
                            @ToolField("Whether the walker steps diagonally; absent for yes")
                            Optional<Boolean> diagonals) {
    }

    /**
     * A cell of a map.
     *
     * @param x the column
     * @param y the row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Cell(@ToolField(value = "Column", min = -16_777_216, max = 16_777_215) int x,
                       @ToolField(value = "Row", min = -16_777_216, max = 16_777_215) int y) {
    }

    /**
     * The output of {@link MapAgent#ROUTE_FIND}.
     *
     * @param found     whether a way exists within the search's reach
     * @param steps     the steps of the way; 0 when none was found
     * @param cost      the cost of the way: 1 for a straight step, the square root of 2 for a diagonal one
     * @param cells     the cells of the way from start to goal, at most {@value #MAX_ROUTE_SHOWN}
     * @param truncated whether the way has more cells than the answer lists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RouteFound(@ToolField("Whether a way exists within the search's reach") boolean found,
                             @ToolField("Steps of the way; 0 when none was found") int steps,
                             @ToolField("Cost of the way: 1 per straight step, 1.414 per diagonal one") double cost,
                             @ToolField("Cells of the way from start to goal") List<Cell> cells,
                             @ToolField("Whether the way has more cells than listed") boolean truncated) {
    }

    /**
     * The arguments of {@link MapAgent#CHECK_MAP}.
     *
     * @param map the map's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CheckMap(@ToolField("Id of the map to check") String map) {
    }
}
