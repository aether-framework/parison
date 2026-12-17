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


package de.splatgames.parison.npc.api.rig;

import de.splatgames.parison.npc.api.internal.Checks;
import org.jetbrains.annotations.NotNull;

/**
 * A slot of a rig a part goes into, such as hair or shoes, drawn in the order of the rig's slots.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key      the key the game reads and other records name it by, a lower-case letter followed by lower-case
 *                 letters, digits and underscores
 * @param name     the name people read; not blank
 * @param required whether every character dressed from the rig needs a part here, such as the base body
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Slot(@NotNull String key, @NotNull String name, boolean required) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the key is not valid or the name is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Slot {
        Checks.key(key, "a slot");
        Checks.name(name, "A slot");
    }

    /**
     * Makes a slot a character may leave empty.
     *
     * @param key  the key
     * @param name the name people read
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the key is not valid or the name is blank
     */
    public Slot(@NotNull final String key, @NotNull final String name) {
        this(key, name, false);
    }
}
