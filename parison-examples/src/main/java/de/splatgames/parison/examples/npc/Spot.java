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

package de.splatgames.parison.examples.npc;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What the example characters module keeps on a spawn point of another module's map: who stands there and where they
 * face, stored as the payload type {@link NpcModule#SPOT}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the character's name
 * @param facing    the direction the character faces, for example {@code down}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Spot(@NotNull String character, @NotNull String facing) {

    /**
     * The codec of the payload's data in its current version.
     */
    public static final Codec<Spot> CODEC = RecordCodecs.derive(Spot.class);

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Spot {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(facing, "facing");
    }
}
