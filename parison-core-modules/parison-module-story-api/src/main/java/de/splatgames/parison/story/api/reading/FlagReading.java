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

import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A flag the story touches, with the points that set it and the points that need it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param flag     the flag
 * @param setBy    the points that set it, in story order
 * @param neededBy the points that need it, in story order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FlagReading(@NotNull FlagName flag,
                          @NotNull @Unmodifiable List<DocumentRef> setBy,
                          @NotNull @Unmodifiable List<DocumentRef> neededBy) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a point is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FlagReading {
        Objects.requireNonNull(flag, "flag");
        setBy = List.copyOf(setBy);
        neededBy = List.copyOf(neededBy);
    }

    /**
     * Tells whether the story needs the flag although no point sets it and the game does not start with it.
     *
     * @return {@code true} if so; always {@code false} for a flag that cannot be read
     */
    public boolean neverSet() {
        return this.flag.presence() == Presence.FOUND && !this.flag.start() && this.setBy.isEmpty()
                && !this.neededBy.isEmpty();
    }

    /**
     * Tells whether the story sets the flag although no point needs it.
     *
     * @return {@code true} if so; always {@code false} for a flag that cannot be read
     */
    public boolean neverNeeded() {
        return this.flag.presence() == Presence.FOUND && !this.setBy.isEmpty() && this.neededBy.isEmpty();
    }
}
