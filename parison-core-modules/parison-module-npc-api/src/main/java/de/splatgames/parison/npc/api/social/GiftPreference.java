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

package de.splatgames.parison.npc.api.social;

import de.splatgames.parison.npc.api.internal.Checks;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * How a character takes a gift of an item.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id       the preference's stable id
 * @param item     the key of the item, as the game names it
 * @param reaction how the character takes it
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record GiftPreference(@NotNull String id, @NotNull String item, @NotNull Reaction reaction) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id or the item key is not valid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GiftPreference {
        Checks.stableId(id, "A gift preference");
        Checks.key(item, "an item");
        Objects.requireNonNull(reaction, "reaction");
    }

    /**
     * How a character takes a gift.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Reaction {

        /**
         * The character loves it.
         */
        LOVE,

        /**
         * The character likes it.
         */
        LIKE,

        /**
         * The character does not care.
         */
        NEUTRAL,

        /**
         * The character dislikes it.
         */
        DISLIKE,

        /**
         * The character hates it.
         */
        HATE
    }
}
