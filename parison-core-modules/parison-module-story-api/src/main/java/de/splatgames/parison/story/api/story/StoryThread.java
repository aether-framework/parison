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

package de.splatgames.parison.story.api.story;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.internal.Checks;
import de.splatgames.parison.story.api.internal.KeepingCodec;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A thread of the story: a question that runs through several points.
 *
 * <p>A text has at most 100,000 characters, a key or an id at most 128 and a list at most 10,000 elements; a value
 * past a limit is refused, never shortened.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id       the id that stays the same while everything else of the thread changes, not blank
 * @param name     the name people read; may be empty while it is typed
 * @param color    the key of a color of the module's palette, never a color value; empty for none, and an unknown key
 *                 is carried along
 * @param question the question the thread keeps open, in the author's words; may be empty
 * @param kept     the stored fields this version does not know, {@link KeptFields#NONE} for a new value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StoryThread(@NotNull String id,
                          @NotNull String name,
                          @NotNull String color,
                          @NotNull String question,
                          @NotNull KeptFields kept) {

    /**
     * Reads and writes the components by name and keeps unknown fields beside them.
     */
    @NotNull
    public static final Codec<StoryThread> CODEC = KeepingCodec.derive(StoryThread.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a component breaks the rules the type names
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StoryThread {
        Checks.key(id, "thread id");
        Checks.text(name, "thread name");
        Checks.optionalKey(color, "thread color");
        Checks.text(question, "thread question");
        Objects.requireNonNull(kept, "kept");
    }
}
