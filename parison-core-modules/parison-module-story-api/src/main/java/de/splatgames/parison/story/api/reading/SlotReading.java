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
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.story.api.story.StorySlot;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A slot of the story with what stands in it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param slot     the slot as it is stored
 * @param progress how far its answer is
 * @param label    the slot's name in the catalog; empty for a slot of another version
 * @param question the question the slot asks; empty for a slot of another version
 * @param points   the points that stand in it, in story order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SlotReading(@NotNull StorySlot slot,
                          @NotNull SlotProgress progress,
                          @NotNull Optional<LocalizedText> label,
                          @NotNull Optional<LocalizedText> question,
                          @NotNull @Unmodifiable List<DocumentRef> points) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a point is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SlotReading {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(progress, "progress");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(question, "question");
        points = List.copyOf(points);
    }
}
