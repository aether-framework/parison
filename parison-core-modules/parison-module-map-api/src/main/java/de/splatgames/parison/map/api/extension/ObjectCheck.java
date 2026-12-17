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

import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.TileMap;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Checks one object of an {@link ObjectKind} beyond what its schema says, such as a door that needs a target.
 *
 * <p>The Map module calls the check for every object of the kind when {@link Maps#problems} runs, and places each
 * problem on the object and its layer and names the contributor as its source, whatever the check set. A check that
 * throws is contained and reported against its contributor; its object then has no problems from it.
 *
 * <p>Implementations are thread-safe, quick and free of side effects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ObjectKind.Builder#check(ObjectCheck)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface ObjectCheck {

    /**
     * Checks an object.
     *
     * @param object the object
     * @param map    the whole map, for checks that look at other objects or layers
     * @return the problems, made with {@link MapProblem#of}; empty if there are none
     */
    @NotNull
    List<MapProblem> check(@NotNull final MapObject object, @NotNull final TileMap map);
}
