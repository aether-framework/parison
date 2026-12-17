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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.npc.api.internal.OneOf;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.Part;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How a character looks: dressed from the parts of a rig, or drawn as one finished sheet.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface Look permits Look.Layered, Look.Sheet {

    /**
     * The stored form: {@code {"layered": {...}}} or {@code {"sheet": {...}}}, each with the record form of its look;
     * the rig, the parts and the sheet inside are references a reference search finds.
     *
     * @since 0.1.0
     */
    @NotNull
    Codec<Look> CODEC = OneOf.<Look>of("A look")
            .or("layered", Layered.class, LayeredForm.CODEC)
            .or("sheet", Sheet.class, RecordCodecs.derive(Sheet.class))
            .build();

    /**
     * Returns the rig the look is laid out by.
     *
     * @return the rig
     */
    @NotNull
    RigRef rig();

    /**
     * Returns the ramp the look recolors each palette of the rig with: by the palette's key, the key of one of its
     * ramps. A palette left out keeps its source colors.
     *
     * @return the recolors, in the order they were given
     */
    @NotNull
    @Unmodifiable
    Map<String, String> recolors();

    /**
     * A look dressed from a rig: a body type and a part per slot, drawn on top of each other.
     *
     * <p>A look names no body type while its rig has none, such as a rig that was just made: then every part made for
     * every body fits it, and the slots are drawn in the rig's order. Once the rig has body types, a look that names
     * none is still valid; the appearance check asks for one.
     *
     * @param rig      the rig
     * <p>In the stored form a look that names no body type leaves the field out; an empty key there is refused.
     *
     * @param bodyType the key of the rig's body type; the empty string while the look names none
     * @param parts    the part in each slot, by the slot's key; a slot without an entry stays empty
     * @param locked   whether variants keep this look's body, parts and recolors and may only add what is not set
     *                 here
     * @param recolors the ramp of each recolored palette, by the palette's key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Layered(@NotNull RigRef rig,
                   @NotNull String bodyType,
                   @NotNull @Unmodifiable Map<String, PartChoice> parts,
                   boolean locked,
                   @NotNull @Unmodifiable Map<String, String> recolors) implements Look {

        /**
         * Validates and copies the components, keeping the order of the slots.
         *
         * @throws NullPointerException     if a component or a key or value of {@code parts} or {@code recolors} is
         *                                  {@code null}
         * @throws IllegalArgumentException if the body type, a slot, a palette or a ramp key is not valid
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Layered {
            Objects.requireNonNull(rig, "rig");
            if (!Objects.requireNonNull(bodyType, "bodyType").isEmpty()) {
                Checks.key(bodyType, "a body type");
            }
            final Map<String, PartChoice> copy = new LinkedHashMap<>();
            Objects.requireNonNull(parts, "parts").forEach((slot, part) ->
                    copy.put(Checks.key(slot, "a slot"), Objects.requireNonNull(part, "part")));
            parts = Collections.unmodifiableMap(copy);
            recolors = Look.copyRecolors(recolors);
        }

        /**
         * Makes a look that keeps the source colors of every palette.
         *
         * @param rig      the rig
         * @param bodyType the key of the rig's body type, or the empty string for none
         * @param parts    the part in each slot, by the slot's key
         * @param locked   whether variants keep this look's body, parts and recolors
         * @throws NullPointerException     if a component or a key or value of {@code parts} is {@code null}
         * @throws IllegalArgumentException if the body type or a slot key is not valid
         */
        public Layered(@NotNull final RigRef rig, @NotNull final String bodyType,
                       @NotNull final Map<String, PartChoice> parts, final boolean locked) {
            this(rig, bodyType, parts, locked, Map.of());
        }

        /**
         * Returns whether a part fits this look's body: a part made for every body always fits, a part made for some
         * bodies only when the look names one of them.
         *
         * @param part the part
         * @return whether it fits
         * @throws NullPointerException if {@code part} is {@code null}
         */
        public boolean fits(@NotNull final Part part) {
            Objects.requireNonNull(part, "part");
            return part.bodyTypes().isEmpty() || this.body().map(part::fits).orElse(false);
        }

        /**
         * Returns the key of the body type the look names, if it names one.
         *
         * @return the key, or empty while the look names none
         */
        @NotNull
        public Optional<String> body() {
            return this.bodyType.isEmpty() ? Optional.empty() : Optional.of(this.bodyType);
        }
    }

    /**
     * A look drawn as one finished sheet, laid out like the rig's frames.
     *
     * @param rig      the rig whose frames the sheet follows
     * @param sheet    the sheet image
     * @param recolors the ramp of each recolored palette, by the palette's key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Sheet(@NotNull RigRef rig,
                 @NotNull AssetRef sheet,
                 @NotNull @Unmodifiable Map<String, String> recolors) implements Look {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if a component or a key or value of {@code recolors} is {@code null}
         * @throws IllegalArgumentException if a palette or a ramp key is not valid
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Sheet {
            Objects.requireNonNull(rig, "rig");
            Objects.requireNonNull(sheet, "sheet");
            recolors = Look.copyRecolors(recolors);
        }

        /**
         * Makes a sheet look that keeps the source colors of every palette.
         *
         * @param rig   the rig whose frames the sheet follows
         * @param sheet the sheet image
         * @throws NullPointerException if a component is {@code null}
         */
        public Sheet(@NotNull final RigRef rig, @NotNull final AssetRef sheet) {
            this(rig, sheet, Map.of());
        }
    }

    /**
     * Validates and copies the recolors of a look, keeping their order.
     *
     * @param recolors the ramp key by palette key
     * @return the unmodifiable copy
     * @throws NullPointerException     if {@code recolors} or a key or value is {@code null}
     * @throws IllegalArgumentException if a key is not valid
     */
    @NotNull
    @Unmodifiable
    private static Map<String, String> copyRecolors(@NotNull final Map<String, String> recolors) {
        final Map<String, String> copy = new LinkedHashMap<>();
        Objects.requireNonNull(recolors, "recolors").forEach((palette, ramp) ->
                copy.put(Checks.key(palette, "a palette"), Checks.key(ramp, "a ramp")));
        return Collections.unmodifiableMap(copy);
    }
}
