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
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.story.api.internal.Checks;
import java.util.List;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How settled a story point is. That a point is in the game is never stored; it follows from what it serves.
 *
 * <p>The set is open: a document written by a newer version may hold an agreement that is not among {@link #KNOWN}. It
 * is read, carried and written back unchanged, and {@link #isKnown()} tells it apart. Stored as the plain key.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key the key, not blank
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Agreement(@NotNull String key) {

    /**
     * A first thought.
     */
    @NotNull
    public static final Agreement IDEA = new Agreement("idea");

    /**
     * Written down, open to change.
     */
    @NotNull
    public static final Agreement DRAFTED = new Agreement("drafted");

    /**
     * Settled by the team.
     */
    @NotNull
    public static final Agreement AGREED = new Agreement("agreed");

    /**
     * The ones this version knows, in the order they are offered.
     */
    @NotNull
    public static final @Unmodifiable List<Agreement> KNOWN = List.of(IDEA, DRAFTED, AGREED);

    /**
     * Reads and writes the key as a text.
     */
    @NotNull
    public static final Codec<Agreement> CODEC = Codecs.STRING.flatXmap(Agreement::read,
            value -> DataResult.success(value.key()));

    /**
     * Validates the key.
     *
     * @throws NullPointerException     if {@code key} is {@code null}
     * @throws IllegalArgumentException if it is blank or longer than 128 characters
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Agreement {
        Checks.key(key, "agreement");
    }

    /**
     * Tells whether this version knows the agreement.
     *
     * @return {@code true} if it is one of {@link #KNOWN}
     */
    @Contract(pure = true)
    public boolean isKnown() {
        return KNOWN.contains(this);
    }

    /**
     * Returns the key.
     *
     * @return the key
     */
    @NotNull
    @Override
    public String toString() {
        return this.key;
    }

    /**
     * Reads a stored key.
     *
     * @param key the key
     * @return the agreement, or an error if the key is not valid
     */
    @NotNull
    private static DataResult<Agreement> read(@NotNull final String key) {
        try {
            return DataResult.success(new Agreement(key));
        } catch (final IllegalArgumentException invalid) {
            return DataResult.error(invalid.getMessage());
        }
    }
}
