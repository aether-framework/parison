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

package de.splatgames.parison.map.api.extension;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.Maps;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * A check of whole maps that another module contributes to {@link MapApi#CHECKS}: a lamp for every lantern sprite, a
 * tree under every perch, one spawn per map.
 *
 * <p>{@link Maps#problems(String)} runs every check of the modules enabled in the project on the map asked for, after
 * the schemas, contracts and roles. A check that throws is contained and reported against its contributor; the Map
 * module names the contributor as the source of each problem it returns.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=mapCheck :
 * spec.contribute(MapApi.CHECKS, context -> context.map().head().layers().isEmpty()
 *         ? List.of(MapProblem.of(MapProblem.Severity.WARNING, "no-layers",
 *                 LocalizedText.of("The map is empty")))
 *         : List.of());
 * }
 *
 * <p>Implementations are thread-safe and free of side effects. Checks run on the server only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapCheckContext
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface MapCheck {

    /**
     * Checks a map.
     *
     * @param context the map, its id and name, and what the Map module knows of kinds, roles and tilesets
     * @return the problems; empty if there are none
     */
    @NotNull
    List<MapProblem> check(@NotNull final MapCheckContext context);
}
