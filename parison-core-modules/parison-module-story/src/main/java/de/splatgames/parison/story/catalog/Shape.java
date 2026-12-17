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

package de.splatgames.parison.story.catalog;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * An order in which a story can be told: a row of slots, each with one question.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id          the stable id a story keeps
 * @param name        the name
 * @param fits        what kind of game the shape suits
 * @param exampleGame the invented game from which the examples of all slots come
 * @param slots       the slots in the order of the story, never empty
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StoryCatalog
 */
public record Shape(@NotNull String id,
                    @NotNull LocalizedText name,
                    @NotNull LocalizedText fits,
                    @NotNull LocalizedText exampleGame,
                    @NotNull @Unmodifiable List<ShapeSlot> slots) {

    /**
     * Checks the components and copies the list.
     *
     * @throws NullPointerException if a component or an element of the list is {@code null}
     * @throws IllegalArgumentException if {@code id} is blank or {@code slots} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Shape {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(fits, "fits");
        Objects.requireNonNull(exampleGame, "exampleGame");
        if (id.isBlank()) {
            throw new IllegalArgumentException("The id is blank");
        }
        slots = List.copyOf(slots);
        if (slots.isEmpty()) {
            throw new IllegalArgumentException("The shape \"" + id + "\" has no slots");
        }
    }
}
