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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A drawing rule of a rig, such as "a hat hides the hair": while a slot holds one of the given parts, other slots
 * are not drawn and some parts are drawn as others.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id    the rule's stable id
 * @param name  the name people read; not blank
 * @param slot  the key of the slot whose part sets the rule off
 * @param parts the ids of the parts in that slot that set it off; empty means any part
 * @param hides the keys of the slots that are not drawn while the rule holds
 * @param swaps parts drawn as other parts while the rule holds, by part id, such as long hair drawn as short hair
 *              under a hat
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Rule(@NotNull String id,
                   @NotNull String name,
                   @NotNull String slot,
                   @NotNull @Unmodifiable List<String> parts,
                   @NotNull @Unmodifiable List<String> hides,
                   @NotNull @Unmodifiable Map<String, String> swaps) {

    /**
     * Validates and copies the components, keeping the order of the swaps.
     *
     * @throws NullPointerException     if a component, an element, a key or a value is {@code null}
     * @throws IllegalArgumentException if an id is not a stable id, the name is blank or a slot key is not valid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Rule {
        Checks.stableId(id, "A rule");
        Checks.name(name, "A rule");
        Checks.key(slot, "a slot");
        parts = List.copyOf(parts);
        parts.forEach(part -> Checks.stableId(part, "A part"));
        hides = List.copyOf(hides);
        hides.forEach(hidden -> Checks.key(hidden, "a slot"));
        final Map<String, String> copy = new LinkedHashMap<>();
        Objects.requireNonNull(swaps, "swaps").forEach((from, to) ->
                copy.put(Checks.stableId(from, "A part"), Checks.stableId(to, "A part")));
        swaps = Collections.unmodifiableMap(copy);
    }

    /**
     * Tells whether a part in the rule's slot sets the rule off.
     *
     * @param part the id of the part in the rule's slot
     * @return whether the rule holds
     * @throws NullPointerException if {@code part} is {@code null}
     */
    public boolean firedBy(@NotNull final String part) {
        Objects.requireNonNull(part, "part");
        return this.parts.isEmpty() || this.parts.contains(part);
    }
}
