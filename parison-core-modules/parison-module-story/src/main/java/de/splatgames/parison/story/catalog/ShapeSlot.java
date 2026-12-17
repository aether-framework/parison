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
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One place in a {@link Shape}: a question whose answer is a piece of the story.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id       the stable id a story keeps beside the answer, unique across all shapes
 * @param label    the short name of the slot
 * @param question the question
 * @param example  an invented answer from the {@linkplain Shape#exampleGame() example game} of the shape
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StoryCatalog
 */
public record ShapeSlot(@NotNull String id,
                        @NotNull LocalizedText label,
                        @NotNull LocalizedText question,
                        @NotNull LocalizedText example) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code id} is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ShapeSlot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(question, "question");
        Objects.requireNonNull(example, "example");
        if (id.isBlank()) {
            throw new IllegalArgumentException("The id is blank");
        }
    }
}
