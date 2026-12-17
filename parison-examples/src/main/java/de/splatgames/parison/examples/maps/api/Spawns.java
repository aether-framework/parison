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

package de.splatgames.parison.examples.maps.api;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The service the example map editor publishes, {@link MapsApi#SPAWNS}: the spawn points of the maps the caller's
 * person may see.
 *
 * <p>A service is bound to one call and used on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface Spawns {

    /**
     * Returns the spawn points of one kind on every map the person may see.
     *
     * @param kind the label of the kind, for example {@code NPC}
     * @return the spawn points, map by map in the order of the maps' names
     */
    @NotNull
    @Unmodifiable
    List<Spawn> ofKind(@NotNull final String kind);
}
