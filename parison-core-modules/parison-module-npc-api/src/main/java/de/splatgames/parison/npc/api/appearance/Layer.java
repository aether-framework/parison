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


package de.splatgames.parison.npc.api.appearance;

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.npc.api.rig.Color;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One sheet of a draw list: what is drawn, in which slot, and which colors are replaced while drawing it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param slot    the key of the slot the layer fills; empty for the one layer of a hand-drawn sheet
 * @param part    the id of the part drawn, after the rig's swaps; empty for a hand-drawn sheet
 * @param sheet   the sheet image, laid out like the rig's frames
 * @param recolor the colors replaced while drawing, source color to new color; a pixel keeps its opacity
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Layer(@NotNull Optional<String> slot,
                    @NotNull Optional<String> part,
                    @NotNull AssetRef sheet,
                    @NotNull @Unmodifiable Map<Color, Color> recolor) {

    /**
     * Validates and copies the components, keeping the order of the recolor.
     *
     * @throws NullPointerException     if a component, a key or a value is {@code null}
     * @throws IllegalArgumentException if the slot key is not valid or the part id is not a stable id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Layer {
        Objects.requireNonNull(slot, "slot").ifPresent(key -> Checks.key(key, "a slot"));
        Objects.requireNonNull(part, "part").ifPresent(id -> Checks.stableId(id, "A part"));
        Objects.requireNonNull(sheet, "sheet");
        final Map<Color, Color> copy = new LinkedHashMap<>();
        Objects.requireNonNull(recolor, "recolor").forEach((from, to) ->
                copy.put(Objects.requireNonNull(from, "from"), Objects.requireNonNull(to, "to")));
        recolor = Collections.unmodifiableMap(copy);
    }
}
