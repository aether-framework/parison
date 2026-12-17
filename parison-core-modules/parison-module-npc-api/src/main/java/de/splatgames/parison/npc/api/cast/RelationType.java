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
 * A kind of relation between two characters the cast offers, such as parent, with the kind the other character has in
 * return, such as child.
 *
 * <p>A relation is stored once on one character and read from both sides: the other side reads the inverse. A kind
 * that reads the same from both sides, such as friend, is its own inverse.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key     the key relations name the kind by and the game reads, a lower-case letter followed by lower-case
 *                letters, digits and underscores; it never changes, the name does
 * @param name    the name people read; not blank
 * @param inverse the key of the kind the other character has in return; the key itself for a kind that reads the
 *                same from both sides
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record RelationType(@NotNull String key, @NotNull String name, @NotNull String inverse) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a key is not valid or the name is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RelationType {
        Checks.key(key, "a relation kind");
        Checks.name(name, "A relation kind");
        Checks.key(inverse, "an inverse relation kind");
    }

    /**
     * Tells whether the kind reads the same from both sides.
     *
     * @return {@code true} if the kind is its own inverse
     */
    public boolean symmetric() {
        return this.key.equals(this.inverse);
    }
}
