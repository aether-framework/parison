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
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.internal.Checks;
import de.splatgames.parison.story.api.internal.KeepingCodec;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A thread a story point belongs to.
 *
 * <p>An element with an id and not a bare text, so two people who add different threads to a point at the same time
 * both keep theirs. The thread may be gone from the head; the point then still names it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id   the id of the thread in the story's head, see {@link
 *             de.splatgames.parison.story.api.story.StoryThread#id()}
 * @param kept the stored fields this version does not know, {@link KeptFields#NONE} for a new value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PointThread(@NotNull String id,
                          @NotNull KeptFields kept) {

    /**
     * Reads and writes the components by name and keeps unknown fields beside them.
     */
    @NotNull
    public static final Codec<PointThread> CODEC = KeepingCodec.derive(PointThread.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a component breaks the rules the type names
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PointThread {
        Checks.key(id, "thread id");
        Objects.requireNonNull(kept, "kept");
    }
}
