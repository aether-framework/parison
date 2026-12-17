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

package de.splatgames.parison.npc.api.schedule.day;

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A place a character does not get to on a day. The character stays where it is and goes on with the next stop.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param stop   the id of the stop it misses, or empty for its home
 * @param reason why it misses the place
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Miss(@NotNull Optional<String> stop, @NotNull MissReason reason) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Miss {
        Objects.requireNonNull(stop, "stop");
        Objects.requireNonNull(reason, "reason");
    }
}
