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

package de.splatgames.parison.cutscene.api.export;

import de.splatgames.parison.cutscene.api.scene.CastMember;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Somebody in an exported scene.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportedCastMember {

    /**
     * The name for the engine.
     */
    @NotNull
    private final String key;

    /**
     * The cast member as stored.
     */
    @NotNull
    private final CastMember stored;

    /**
     * Where they are at the start, or {@code null}.
     */
    @Nullable
    private final ExportedSpot start;

    /**
     * Creates a cast member.
     *
     * @param key    the name for the engine
     * @param stored the cast member as stored
     * @param start  where they are at the start, or {@code null}
     */
    private ExportedCastMember(@NotNull final String key, @NotNull final CastMember stored,
                               @Nullable final ExportedSpot start) {
        this.key = key;
        this.stored = stored;
        this.start = start;
    }

    /**
     * Returns a cast member who starts at no spot.
     *
     * @param key    the name for the engine
     * @param stored the cast member as stored
     * @return the cast member
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ExportedCastMember of(@NotNull final String key, @NotNull final CastMember stored) {
        return new ExportedCastMember(Objects.requireNonNull(key, "key"), Objects.requireNonNull(stored, "stored"),
                null);
    }

    /**
     * Returns this cast member, starting at a spot.
     *
     * @param spot the spot
     * @return the copy
     * @throws NullPointerException if {@code spot} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ExportedCastMember startingAt(@NotNull final ExportedSpot spot) {
        return new ExportedCastMember(this.key, this.stored, Objects.requireNonNull(spot, "spot"));
    }

    /**
     * Returns the name for the engine.
     *
     * @return the character's key, or the id in the cast for the player and an extra
     */
    @NotNull
    public String key() {
        return this.key;
    }

    /**
     * Returns where they are when the scene starts.
     *
     * @return the spot, or empty if they come in later, start by their day or start wherever they are;
     *         {@link CastMember#from()} tells which
     */
    @NotNull
    public Optional<ExportedSpot> start() {
        return Optional.ofNullable(this.start);
    }

    /**
     * Returns the cast member as stored, with the look and what becomes of them afterward.
     *
     * @return the cast member
     */
    @NotNull
    public CastMember stored() {
        return this.stored;
    }
}
