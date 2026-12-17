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

package de.splatgames.parison.story.api.reading;

import de.splatgames.parison.world.api.declaration.FlagRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A flag the story sets or needs, with its key.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param flag     the flag
 * @param presence whether the flag could be read
 * @param key      the key the game reads; empty if the flag could not be read
 * @param start    whether the game starts with the flag set; {@code false} if the flag could not be read
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FlagName(@NotNull FlagRef flag, @NotNull Presence presence, @NotNull String key, boolean start) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a flag that could not be read has a key or a start value
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FlagName {
        Objects.requireNonNull(flag, "flag");
        Objects.requireNonNull(presence, "presence");
        Objects.requireNonNull(key, "key");
        if (presence != Presence.FOUND && (!key.isEmpty() || start)) {
            throw new IllegalArgumentException("A flag that cannot be read has no key and no start value");
        }
    }

    /**
     * Returns the id of the flag across the project.
     *
     * @return {@code <world document id>#<flag id>}
     */
    @NotNull
    public String id() {
        return this.flag.target();
    }

    /**
     * Returns what to call the flag in a list or a sentence.
     *
     * @return the key, or the id while the flag cannot be read
     */
    @NotNull
    public String label() {
        return this.key.isEmpty() ? this.id() : this.key;
    }
}
