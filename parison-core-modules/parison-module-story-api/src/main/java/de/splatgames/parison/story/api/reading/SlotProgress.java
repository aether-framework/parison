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

import de.splatgames.parison.story.api.story.SlotState;
import de.splatgames.parison.story.api.story.StorySlot;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * How far the answer of a slot is. None of the values is a mistake: a story is allowed to have open questions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum SlotProgress {

    /**
     * There is an answer.
     */
    FILLED,

    /**
     * The author wants to be asked again later.
     */
    LATER,

    /**
     * Nobody has answered yet.
     */
    OPEN;

    /**
     * Works out the progress of a slot. An answer that is not blank counts as filled, whatever the slot's stored
     * state says.
     *
     * @param slot the slot
     * @return the progress
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    @NotNull
    public static SlotProgress of(@NotNull final StorySlot slot) {
        Objects.requireNonNull(slot, "slot");
        if (!slot.answer().isBlank()) {
            return FILLED;
        }
        return slot.state().equals(SlotState.ASK_LATER) ? LATER : OPEN;
    }
}
