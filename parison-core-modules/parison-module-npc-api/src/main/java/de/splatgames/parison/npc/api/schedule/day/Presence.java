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

import de.splatgames.parison.npc.api.reference.CharacterRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A character present on a map at one moment, and where on it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the character
 * @param position  where it is
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Presence(@NotNull CharacterRef character, @NotNull Position position) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Presence {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(position, "position");
    }
}
