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
import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.npc.api.reference.RigRef;
import java.lang.invoke.MethodHandles;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The stored form of a {@link Look.Layered}: the same fields, with the body type left out while the look names none.
 *
 * <p>A look keeps "no body type" as the empty string so its shape stays the one the export view promises; the stored
 * form leaves the field out instead and refuses an empty key, so a look a person saves never carries one.
 *
 * @param rig      the rig
 * @param bodyType the key of the rig's body type, if the look names one
 * @param parts    the part in each slot, by the slot's key
 * @param locked   whether variants keep this look's body, parts and recolors
 * @param recolors the ramp of each recolored palette, by the palette's key
 * @author Erik Pförtner
 * @since 0.1.0
 */
record LayeredForm(@NotNull RigRef rig,
                   @NotNull Optional<String> bodyType,
                   @NotNull Map<String, PartChoice> parts,
                   boolean locked,
                   @NotNull Map<String, String> recolors) {

    /**
     * The codec of a layered look: its stored form, turned into the look and back.
     */
    @NotNull
    static final Codec<Look.Layered> CODEC = RecordCodecs.derive(MethodHandles.lookup(), LayeredForm.class)
            .xmap(LayeredForm::look, LayeredForm::of);

    /**
     * Validates the form as the look it describes, and the body type a key when present, never the empty string;
     * decoding turns what is thrown here into an error that names the record.
     *
     * @throws NullPointerException     if a component or a key or value of {@code parts} or {@code recolors} is
     *                                  {@code null}
     * @throws IllegalArgumentException if the body type, a slot, a palette or a ramp key is not valid
     */
    @SuppressWarnings("RequireJavadocComplete")
    LayeredForm {
        Objects.requireNonNull(bodyType, "bodyType").ifPresent(body -> Checks.key(body, "a body type"));
        new Look.Layered(rig, bodyType.orElse(""), parts, locked, recolors);
    }

    /**
     * Returns the stored form of a look.
     *
     * @param look the look
     * @return its stored form
     */
    @NotNull
    private static LayeredForm of(@NotNull final Look.Layered look) {
        return new LayeredForm(look.rig(), look.body(), look.parts(), look.locked(), look.recolors());
    }

    /**
     * Returns the look this stored form describes.
     *
     * @return the look
     */
    @NotNull
    private Look.Layered look() {
        return new Look.Layered(this.rig, this.bodyType.orElse(""), this.parts, this.locked, this.recolors);
    }
}
