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

package de.splatgames.parison.cutscene.api.core;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.npc.api.schedule.Facing;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link CoreSteps#PLACE} stores: who stands somewhere from one moment to the next.
 *
 * @param who    the id of the cast member
 * @param at     where they stand from now on
 * @param facing where they look; empty for as before
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Place(@NotNull String who, @NotNull Spot at, @NotNull Optional<Facing> facing) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Place {
        Objects.requireNonNull(who, "who");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(facing, "facing");
    }
}
