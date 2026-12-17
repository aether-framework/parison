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

package de.splatgames.parison.npc.api.export;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import de.splatgames.parison.npc.api.schedule.StopTime;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * One stop of an exported plan: where the character goes, when, which way it faces there and what it does.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id       the stop's stable id
 * @param at       the place on a map
 * @param time     when the character leaves for the stop or arrives there
 * @param facing   the way the character faces at the stop, or empty for any
 * @param activity what the character does there, by the activity's id with its key and name, or empty
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedStop(@NotNull String id,
                           @NotNull LocationRef at,
                           @NotNull StopTime time,
                           @NotNull Optional<Facing> facing,
                           @NotNull Optional<ExportedRef> activity) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedStop {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(facing, "facing");
        Objects.requireNonNull(activity, "activity");
    }
}
