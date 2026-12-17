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
package de.splatgames.parison.glazz2d.agent;

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.glazz2d.contract.ContractChecks;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;

/**
 * The tool {@link Glazz2dAgent#CONTRACT_PROBLEMS_READ}: whether a map follows the Glazz2D engine's contract, and the
 * problems the engine's checks find on it.
 *
 * <p>The problems are those the Map module reports for the map from the checks this module contributes, through the
 * Map module's service: the same list people see in the editor, found with the map's tilesets and the project's
 * object kinds, never a second reading of the rules. The tool changes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContractTool {

    /**
     * The range of versions of the Map module's service the tool works with.
     */
    @NotNull
    static final String MAPS_RANGE = "^1.2";

    /**
     * Prevents instantiation; the tool is a function.
     */
    private ContractTool() {
    }

    /**
     * Reads the contract's problems of a map.
     *
     * @param call the call
     * @return whether the contract was checked, and its problems
     * @throws ToolFailure if the caller may read no map of the id, the Map module's service is not available, or the
     *                     map is too large for the Map module to check
     */
    @NotNull
    static ToolResult<ContractReading.ContractRead> read(@NotNull final ToolCall<ContractReading.ReadContract> call)
            throws ToolFailure {
        final ContractReading.ReadContract input = call.input();
        final MapSource.OpenMap map = MapSource.of(call).head(input.map());
        final Maps maps = call.services().find(MapApi.MAPS, MAPS_RANGE).orElseThrow(() -> new ToolFailure(
                "The Map module's service that checks maps is not available in this project"));
        if (maps.map(map.id()).isEmpty()) {
            throw new ToolFailure("The Map module cannot check the map " + map.id() + " as a whole; it is too large "
                    + "to read at once");
        }
        final List<MapProblem> found = new ArrayList<>();
        for (final MapProblem problem : maps.problems(map.id())) {
            if (problem.source().equals(Glazz2dModule.ID.value())) {
                found.add(problem);
            }
        }
        found.sort(Comparator.comparing(MapProblem::severity));
        final int limit = input.limit().orElse(ContractReading.MAX_PROBLEMS);
        final List<ContractReading.Problem> shown = new ArrayList<>();
        int errors = 0;
        for (final MapProblem problem : found) {
            if (problem.severity() == MapProblem.Severity.ERROR) {
                errors++;
            }
            if (shown.size() < limit) {
                shown.add(problem(problem));
            }
        }
        final String why = why(map.head());
        return ToolResult.of(new ContractReading.ContractRead(map.id(), map.name(), why.isEmpty(),
                why.isEmpty() ? "The map is one of the engine's: finite, orthogonal and carrying the map property "
                        + ContractChecks.MARKER + ", so every rule of the contract was checked." : why,
                errors, found.size() - errors, List.copyOf(shown), found.size() > shown.size()));
    }

    /**
     * Explains why the contract does not apply to a map, as {@link ContractChecks} decides it.
     *
     * @param head the map's head
     * @return the reason, in English; empty if the contract applies
     */
    @NotNull
    static String why(@NotNull final MapHead head) {
        if (!"orthogonal".equals(head.orientation())) {
            return "The map is " + head.orientation() + "; the engine reads only orthogonal maps, so the contract is "
                    + "not checked. Only layers classed as the engine's collision are reported.";
        }
        if (head.infinite()) {
            return "The map is infinite; its world carries its collision, and the contract is checked on finite maps "
                    + "only.";
        }
        if (head.properties().stream().noneMatch(property -> property.name().equals(ContractChecks.MARKER))) {
            return "The map has no map property " + ContractChecks.MARKER + ", which marks the engine's maps, so the "
                    + "contract is not checked.";
        }
        return "";
    }

    /**
     * Converts a problem for the agent.
     *
     * @param problem the problem
     * @return the problem as the tool returns it
     */
    @NotNull
    private static ContractReading.Problem problem(@NotNull final MapProblem problem) {
        return new ContractReading.Problem(problem.severity().name().toLowerCase(Locale.ROOT), problem.code(),
                problem.message().text(), problem.layer(), problem.object(),
                problem.cell().map(cell -> cell.x()), problem.cell().map(cell -> cell.y()));
    }
}
