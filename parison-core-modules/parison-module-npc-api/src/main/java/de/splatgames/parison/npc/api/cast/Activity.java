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

package de.splatgames.parison.npc.api.cast;

import de.splatgames.parison.npc.api.internal.Checks;
import org.jetbrains.annotations.NotNull;

/**
 * Something a character does at a stop, such as fishing or reading, which the game plays as an animation.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id   the stable id references hold
 * @param key  the key the game reads, a lower-case letter followed by lower-case
 *             letters, digits and underscores
 * @param name the name people read; not blank
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Activity(@NotNull String id, @NotNull String key, @NotNull String name) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id, the key is not valid or the name is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Activity {
        Checks.stableId(id, "An activity");
        Checks.key(key, "an activity");
        Checks.name(name, "An activity");
    }
}
