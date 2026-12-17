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

package de.splatgames.parison.map.agent;

import de.splatgames.parison.map.agent.MapReader.OpenMap;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.agent.MapChecking;
import de.splatgames.parison.map.api.agent.MapChecking.Cell;
import de.splatgames.parison.map.api.agent.MapChecking.FindRoute;
import de.splatgames.parison.map.api.agent.MapChecking.ListProblems;
import de.splatgames.parison.map.api.agent.MapChecking.ProblemsFound;
import de.splatgames.parison.map.api.agent.MapChecking.RouteFound;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.service.MapsService;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The checking tools of the Map module: list a map's problems and find a way between two cells.
 *
 * <p>Both ask the Map module's service {@link MapApi#MAPS}, as Parison opens it for the call, so the checks and the
 * walkability other modules contribute count as they do in the editor. Where the call offers no such service, as in a
 * test without one, a service over the call's own documents answers, with the Map module's own checks only.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CheckTools {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private CheckTools() {
    }

    /**
     * Lists a map's problems, errors first.
     *
     * @param call the call
     * @return the problems
     * @throws ToolFailure if the caller has no such map to read
     */
    @NotNull
    public static ToolResult<ProblemsFound> problems(@NotNull final ToolCall<ListProblems> call) throws ToolFailure {
        final OpenMap map = MapReader.of(call).open(call.input().map());
        final List<MapProblem> all = new ArrayList<>(maps(call.services(), call.project(), call.caller(),
                call.documents()).problems(map.id()));
        all.sort(Comparator.comparing(MapProblem::severity));
        final List<ProblemsFound.Problem> shown = new ArrayList<>();
        for (final MapProblem problem : all.subList(0, Math.min(all.size(), call.input().limit()))) {
            shown.add(new ProblemsFound.Problem(problem.severity(), problem.code(), problem.message().text(),
                    problem.layer(), problem.object(), problem.cell().map(CellPoint::x),
                    problem.cell().map(CellPoint::y), problem.source()));
        }
        return ToolResult.of(new ProblemsFound(shown, all.size() > shown.size()));
    }

    /**
     * Finds a way between two cells.
     *
     * @param call the call
     * @return the way, or that there is none within reach
     * @throws ToolFailure if the caller has no such map to read
     */
    @NotNull
    public static ToolResult<RouteFound> route(@NotNull final ToolCall<FindRoute> call) throws ToolFailure {
        final FindRoute input = call.input();
        final OpenMap map = MapReader.of(call).open(input.map());
        final String kind = input.walker().orElse(Walker.PERSON.kind());
        if (kind.isBlank()) {
            throw new ToolFailure("A walker has a kind, such as person; leave it out for a person");
        }
        final Walker walker = new Walker(kind, input.diagonals().orElse(true));
        final Optional<Route> route = maps(call.services(), call.project(), call.caller(), call.documents())
                .route(map.id(), point(input.from()), point(input.to()), walker);
        if (route.isEmpty()) {
            return ToolResult.of(new RouteFound(false, 0, 0.0, List.of(), false));
        }
        final List<Cell> cells = new ArrayList<>();
        for (final CellPoint cell : route.get().cells()) {
            if (cells.size() == MapChecking.MAX_ROUTE_SHOWN) {
                break;
            }
            cells.add(new Cell(cell.x(), cell.y()));
        }
        return ToolResult.of(new RouteFound(true, route.get().steps(), route.get().cost(), cells,
                route.get().cells().size() > cells.size()));
    }

    /**
     * Returns the Map module's service for a call: the one Parison opens, or one over the call's documents.
     *
     * @param services  the call's services
     * @param project   the project's id
     * @param caller    who calls
     * @param documents the call's documents
     * @return the service
     */
    @NotNull
    static Maps maps(@NotNull final Services services,
                     @NotNull final String project,
                     @NotNull final ToolCaller caller,
                     @NotNull final ProjectDocuments documents) {
        return services.find(MapApi.MAPS).orElseGet(() -> new MapsService(ServiceCall.of(project,
                new ServiceCaller(caller.person(), MapApi.ID), documents)));
    }

    /**
     * Returns a cell as a point.
     *
     * @param cell the cell
     * @return the point
     */
    @NotNull
    private static CellPoint point(@NotNull final Cell cell) {
        return new CellPoint(cell.x(), cell.y());
    }
}
