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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.world.api.declaration.FlagRef;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Answers what a {@link Reading} needs to know about things that lie outside the story's own documents: the names of
 * characters, the keys of flags and the words of the shipped story shapes.
 *
 * <p>Parison implements it for the {@link de.splatgames.parison.story.api.StoryService}. A test implements it with
 * fixed names, or uses {@link #none()}.
 *
 * <p>Implementations answer the same question the same way for as long as one reading is made, and are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface Surroundings {

    /**
     * Returns surroundings that know nothing: every character and flag is {@link Presence#UNAVAILABLE}, and no slot
     * has a label.
     *
     * @return the surroundings
     */
    @NotNull
    static Surroundings none() {
        return new NoSurroundings();
    }

    /**
     * Names a character.
     *
     * @param character the character
     * @return the character with its name, or with the reason why it has none
     */
    @NotNull
    default PersonName person(@NotNull final CharacterRef character) {
        return new PersonName(character, Presence.UNAVAILABLE, "");
    }

    /**
     * Names a flag.
     *
     * @param flag the flag
     * @return the flag with its key, or with the reason why it has none
     */
    @NotNull
    default FlagName flag(@NotNull final FlagRef flag) {
        return new FlagName(flag, Presence.UNAVAILABLE, "", false);
    }

    /**
     * Returns the name of a slot of a shipped shape.
     *
     * @param shapeSlot the slot's key in the catalog
     * @return the name, or empty if the catalog has no such slot
     */
    @NotNull
    default Optional<LocalizedText> slotLabel(@NotNull final String shapeSlot) {
        return Optional.empty();
    }

    /**
     * Returns the question a slot of a shipped shape asks.
     *
     * @param shapeSlot the slot's key in the catalog
     * @return the question, or empty if the catalog has no such slot
     */
    @NotNull
    default Optional<LocalizedText> slotQuestion(@NotNull final String shapeSlot) {
        return Optional.empty();
    }
}
