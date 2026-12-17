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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A kind of spawn point another module adds to the example map editor.
 *
 * <p>Contributions are used from any thread for as long as the server runs, so implementations are stateless.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface SpawnKind {

    /**
     * Returns the label the map editor shows for the kind.
     *
     * @return the label, for example {@code NPC}
     */
    @NotNull
    String label();

    /**
     * Describes a spawn point for the map's export, if the kind has something to say about it.
     *
     * @param spawn the spawn point, as the map editor passes it
     * @return the description, for example {@code npc=bram}, or {@code null} to add nothing
     */
    @Nullable
    String describe(@NotNull final Spawn spawn);
}
