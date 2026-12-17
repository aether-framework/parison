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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How the player can befriend a character: its birthday, whether it can be courted, and the gifts it likes.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param birthday    the birthday, or empty for none
 * @param romanceable whether the player can court the character
 * @param gifts       how it takes gifts, in the order they are shown; distinct ids and items
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Social(@NotNull Optional<Birthday> birthday, boolean romanceable,
                     @NotNull @Unmodifiable List<GiftPreference> gifts) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if two preferences share an id or an item
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Social {
        Objects.requireNonNull(birthday, "birthday");
        gifts = List.copyOf(gifts);
        Checks.distinct(gifts, GiftPreference::id, "gift preferences");
        Checks.distinct(gifts, GiftPreference::item, "gift preferences");
    }
}
