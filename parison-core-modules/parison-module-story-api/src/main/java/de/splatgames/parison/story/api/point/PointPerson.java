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

package de.splatgames.parison.story.api.point;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.internal.Checks;
import de.splatgames.parison.story.api.internal.KeepingCodec;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A character who takes part in a story point.
 *
 * <p>The same character may be in two entries, which is what two people adding it at the same time leaves; readers
 * count it once. The reference is tracked: the character shows the point among its uses and is not deleted while it
 * is named.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id        the id that stays the same while everything else of the entry changes, not blank
 * @param character the character
 * @param kept      the stored fields this version does not know, {@link KeptFields#NONE} for a new value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PointPerson(@NotNull String id,
                          @NotNull CharacterRef character,
                          @NotNull KeptFields kept) {

    /**
     * Reads and writes the components by name and keeps unknown fields beside them.
     */
    @NotNull
    public static final Codec<PointPerson> CODEC = KeepingCodec.derive(PointPerson.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a component breaks the rules the type names
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PointPerson {
        Checks.key(id, "entry id");
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(kept, "kept");
    }
}
