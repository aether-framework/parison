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
 * A place in the chosen shape that asks the author one question, with the answer.
 *
 * <p>The label and the question are looked up by {@code shapeSlot} and never stored, so correcting a wording touches no
 * document. Two slots of a story may name the same {@code shapeSlot}: that is what two people picking a shape at the
 * same moment leaves, and both answers stay.
 *
 * <p>A text has at most 100,000 characters, a key or an id at most 128 and a list at most 10,000 elements; a value
 * past a limit is refused, never shortened.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id        the id that stays the same while everything else of the slot changes, not blank
 * @param shapeSlot the key of the slot in the catalog of shapes, which holds its label and question
 * @param answer    the author's answer; may be empty
 * @param state     how far the answer is
 * @param kept      the stored fields this version does not know, {@link KeptFields#NONE} for a new value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StorySlot(@NotNull String id,
                        @NotNull String shapeSlot,
                        @NotNull String answer,
                        @NotNull SlotState state,
                        @NotNull KeptFields kept) {

    /**
     * Reads and writes the components by name and keeps unknown fields beside them.
     */
    @NotNull
    public static final Codec<StorySlot> CODEC = KeepingCodec.derive(StorySlot.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a component breaks the rules the type names
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StorySlot {
        Checks.key(id, "slot id");
        Checks.key(shapeSlot, "shape slot");
        Checks.text(answer, "slot answer");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(kept, "kept");
    }
}
