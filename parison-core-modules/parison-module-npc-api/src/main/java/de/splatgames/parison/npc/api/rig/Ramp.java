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
 * One coloring of a palette, such as dark hair: a color for each of the palette's source colors.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key    the key looks choose it by, a lower-case letter followed by lower-case letters, digits and
 *               underscores
 * @param name   the name people read; not blank
 * @param colors the colors that replace the palette's source colors, in the same order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Ramp(@NotNull String key, @NotNull String name, @NotNull @Unmodifiable List<Color> colors) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if the key is not valid or the name is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Ramp {
        Checks.key(key, "a ramp");
        Checks.name(name, "A ramp");
        colors = List.copyOf(colors);
    }
}
