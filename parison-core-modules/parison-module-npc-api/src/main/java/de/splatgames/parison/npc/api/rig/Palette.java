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
 * A palette of a rig, such as skin or hair: the colors parts are drawn in and the ramps a look may recolor them with.
 *
 * <p>A look that chooses a ramp of the palette draws every pixel of a part that uses the palette and has the
 * palette's {@code n}-th source color in the ramp's {@code n}-th color, keeping the pixel's opacity.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key    the key parts and looks name it by, a lower-case letter followed by lower-case letters, digits and
 *               underscores
 * @param name   the name people read; not blank
 * @param source the colors the parts are drawn in; distinct
 * @param ramps  the colorings a look may choose; distinct keys, each with as many colors as {@code source}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Palette(@NotNull String key,
                      @NotNull String name,
                      @NotNull @Unmodifiable List<Color> source,
                      @NotNull @Unmodifiable List<Ramp> ramps) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if the key is not valid, the name is blank, a source color repeats, two ramps
     *                                  share a key or a ramp's colors do not match the source colors in number
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Palette {
        Checks.key(key, "a palette");
        Checks.name(name, "A palette");
        source = List.copyOf(source);
        ramps = List.copyOf(ramps);
        Checks.distinct(source, Color::hex, "source colors");
        Checks.distinct(ramps, Ramp::key, "ramps");
        for (final Ramp ramp : ramps) {
            if (ramp.colors().size() != source.size()) {
                throw new IllegalArgumentException("The ramp " + ramp.name() + " has " + ramp.colors().size()
                        + " colors for the " + source.size() + " source colors of the palette " + name);
            }
        }
    }
}
