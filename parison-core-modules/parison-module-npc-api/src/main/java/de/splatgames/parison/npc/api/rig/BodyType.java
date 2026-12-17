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
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A body of a rig, such as slim or broad, which the rig's parts are drawn for.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key       the key the game reads and other records name it by, a lower-case letter followed by lower-case
 *                  letters, digits and underscores
 * @param name      the name people read; not blank
 * @param drawOrder the keys of the slots in the order this body draws them, bottom first; slots it leaves out follow
 *                  in the rig's order, and an empty list draws the rig's order; distinct
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record BodyType(@NotNull String key, @NotNull String name, @NotNull @Unmodifiable List<String> drawOrder) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a key is not valid, a slot repeats or the name is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BodyType {
        Checks.key(key, "a body type");
        Checks.name(name, "A body type");
        drawOrder = List.copyOf(drawOrder);
        drawOrder.forEach(slot -> Checks.key(slot, "a slot"));
        Checks.distinct(drawOrder, slot -> slot, "slots of the draw order");
    }

    /**
     * Makes a body that draws the slots in the rig's order.
     *
     * @param key  the key
     * @param name the name people read
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the key is not valid or the name is blank
     */
    public BodyType(@NotNull final String key, @NotNull final String name) {
        this(key, name, List.of());
    }
}
