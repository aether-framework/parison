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

package de.splatgames.parison.examples.shops;

import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import de.splatgames.parison.world.api.effect.WorldMoment;
import org.jetbrains.annotations.NotNull;

/**
 * What the player holds, as a fact of the shops module: the world does not know items, yet a scene can give one and a
 * condition can ask for it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Pocket {

    /**
     * Not instantiated.
     */
    private Pocket() {
    }

    // @start region="factOfAModule"
    /**
     * Names the fact: how many of an item the player holds.
     *
     * @param item the item
     * @return the fact
     */
    @NotNull
    public static FactKey held(@NotNull final String item) {
        return FactKey.count("acme.shops:item", item);
    }

    /**
     * Gives the player items.
     *
     * @param item  the item
     * @param count how many
     * @return the change
     */
    @NotNull
    public static Effect give(@NotNull final String item, final int count) {
        return Effect.fact(held(item), Effect.Change.ADD, new VariableValue.IntegerValue(count));
    }

    /**
     * Tells whether the player holds an item.
     *
     * @param moment the moment of the game
     * @param item   the item
     * @return whether the player holds one; unknown if nobody knows
     */
    @NotNull
    public static Truth has(@NotNull final WorldMoment moment, @NotNull final String item) {
        return moment.fact(held(item)).atLeast(1);
    }
    // @end
}
