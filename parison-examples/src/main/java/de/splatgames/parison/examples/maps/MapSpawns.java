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

package de.splatgames.parison.examples.maps;

import de.splatgames.parison.examples.maps.api.Spawn;
import de.splatgames.parison.examples.maps.api.Spawns;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.service.ServiceCall;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The example map editor's service {@link de.splatgames.parison.examples.maps.api.MapsApi#SPAWNS}, created for each
 * call: it reads the maps only through the call, so a map in a folder the person may not see is never read.
 *
 * <p>Instances are confined to their call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapSpawns implements Spawns {

    /**
     * The call the service answers.
     */
    @NotNull
    private final ServiceCall call;

    /**
     * Creates the service for one call.
     *
     * @param call the project, the caller and the maps the caller's person may see
     * @throws NullPointerException if {@code call} is {@code null}
     */
    public MapSpawns(@NotNull final ServiceCall call) {
        this.call = Objects.requireNonNull(call, "call");
    }

    /**
     * Returns the spawn points of one kind on the visible maps.
     *
     * @param kind the label of the kind
     * @return the spawn points in the order of the maps and of their points
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    @Override
    public List<Spawn> ofKind(@NotNull final String kind) {
        Objects.requireNonNull(kind, "kind");
        final List<Spawn> found = new ArrayList<>();
        for (final ProjectDocument<SpawnMap> map : this.call.documents().documents(MapsModule.MAP)) {
            for (final Spawn spawn : map.content().spawns()) {
                if (spawn.kind().equals(kind)) {
                    found.add(spawn);
                }
            }
        }
        return List.copyOf(found);
    }
}
