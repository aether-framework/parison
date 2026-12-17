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

package de.splatgames.parison.npc.api.schedule;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A place a character goes to in a plan, when, which way it faces there and what it does.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id       the stop's stable id
 * @param at       the location on a map
 * @param time     when the character sets out for the stop, or by when it arrives there
 * @param facing   the direction it faces there, or empty to keep the one it arrived with
 * @param activity what it does there, or empty for standing
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Stop(@NotNull String id,
                   @NotNull LocationRef at,
                   @NotNull StopTime time,
                   @NotNull Optional<Facing> facing,
                   @NotNull Optional<ActivityRef> activity) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Stop {
        Checks.stableId(id, "A stop");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(facing, "facing");
        Objects.requireNonNull(activity, "activity");
    }
}
