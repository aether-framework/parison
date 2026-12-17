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

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.internal.Checks;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A part of a rig, such as a hair style: a sheet laid out like the rig's frames that goes into one slot.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id        the part's stable id, which {@link de.splatgames.parison.npc.api.reference.PartRef}s hold
 * @param slot      the key of the slot it goes into
 * @param name      the name people read; not blank
 * @param sheet     the sheet image
 * @param bodyTypes the keys of the bodies the part is drawn for; empty means every body
 * @param palettes  the keys of the palettes whose source colors the part is drawn in, which a look may recolor
 * @param license   the license the sheet is under, such as {@code CC-BY-SA-4.0}; not blank when present
 * @param credits   who made the sheet, as the credits of an export name them; not blank when present
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Part(@NotNull String id,
                   @NotNull String slot,
                   @NotNull String name,
                   @NotNull AssetRef sheet,
                   @NotNull @Unmodifiable List<String> bodyTypes,
                   @NotNull @Unmodifiable List<String> palettes,
                   @NotNull Optional<String> license,
                   @NotNull Optional<String> credits) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id, a key is not valid or repeats, or the name, the
     *                                  license or the credits are blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Part {
        Checks.stableId(id, "A part");
        Checks.key(slot, "a slot");
        Checks.name(name, "A part");
        Objects.requireNonNull(sheet, "sheet");
        bodyTypes = List.copyOf(bodyTypes);
        bodyTypes.forEach(body -> Checks.key(body, "a body type"));
        Checks.distinct(bodyTypes, body -> body, "body types");
        palettes = List.copyOf(palettes);
        palettes.forEach(palette -> Checks.key(palette, "a palette"));
        Checks.distinct(palettes, palette -> palette, "palettes");
        if (Objects.requireNonNull(license, "license").filter(String::isBlank).isPresent()
                || Objects.requireNonNull(credits, "credits").filter(String::isBlank).isPresent()) {
            throw new IllegalArgumentException("The license and the credits of the part " + name
                    + " are left out or not blank");
        }
    }

    /**
     * Makes a part for every body, in no palette, without license or credits.
     *
     * @param id    the part's stable id
     * @param slot  the key of the slot it goes into
     * @param name  the name people read
     * @param sheet the sheet image
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id, the slot key is not valid or the name is blank
     */
    public Part(@NotNull final String id, @NotNull final String slot, @NotNull final String name,
                @NotNull final AssetRef sheet) {
        this(id, slot, name, sheet, List.of(), List.of(), Optional.empty(), Optional.empty());
    }

    /**
     * Tells whether the part is drawn for a body.
     *
     * @param bodyType the key of the body
     * @return whether the part fits it
     * @throws NullPointerException if {@code bodyType} is {@code null}
     */
    public boolean fits(@NotNull final String bodyType) {
        Objects.requireNonNull(bodyType, "bodyType");
        return this.bodyTypes.isEmpty() || this.bodyTypes.contains(bodyType);
    }
}
