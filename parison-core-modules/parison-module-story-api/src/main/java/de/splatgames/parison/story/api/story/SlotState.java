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
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.story.api.internal.Checks;
import java.util.List;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How far the answer of a slot is.
 *
 * <p>The set is open: a document written by a newer version may hold a slot state that is not among {@link #KNOWN}. It
 * is read, carried and written back unchanged, and {@link #isKnown()} tells it apart. Stored as the plain key.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key the key, not blank
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SlotState(@NotNull String key) {

    /**
     * Not answered yet.
     */
    @NotNull
    public static final SlotState OPEN = new SlotState("open");

    /**
     * Put off on purpose: the person wants to be asked again.
     */
    @NotNull
    public static final SlotState ASK_LATER = new SlotState("ask-later");

    /**
     * Answered. The answer decides, not this state: a slot with an answer counts as answered whatever state is
     * stored, and one without an answer counts as {@link #OPEN} even if this is.
     */
    @NotNull
    public static final SlotState FILLED = new SlotState("filled");

    /**
     * The ones this version knows, in the order they are offered.
     */
    @NotNull
    public static final @Unmodifiable List<SlotState> KNOWN = List.of(OPEN, ASK_LATER, FILLED);

    /**
     * Reads and writes the key as a text.
     */
    @NotNull
    public static final Codec<SlotState> CODEC = Codecs.STRING.flatXmap(SlotState::read,
            value -> DataResult.success(value.key()));

    /**
     * Validates the key.
     *
     * @throws NullPointerException     if {@code key} is {@code null}
     * @throws IllegalArgumentException if it is blank or longer than 128 characters
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SlotState {
        Checks.key(key, "slot state");
    }

    /**
     * Tells whether this version knows the slot state.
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
     * @return the slot state, or an error if the key is not valid
     */
    @NotNull
    private static DataResult<SlotState> read(@NotNull final String key) {
        try {
            return DataResult.success(new SlotState(key));
        } catch (final IllegalArgumentException invalid) {
            return DataResult.error(invalid.getMessage());
        }
    }
}
