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
 * One of the questions a person answers before anything else, so that a new story never starts on an empty page.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id       the stable id under which a story keeps the answer
 * @param kind     how the question is answered
 * @param question the question
 * @param hint     a sentence that takes the fear out of answering, shown below the question
 * @param example  an invented answer that starts with the kind of game it belongs to
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StoryCatalog
 */
public record StarterQuestion(@NotNull String id,
                              @NotNull AnswerKind kind,
                              @NotNull LocalizedText question,
                              @NotNull LocalizedText hint,
                              @NotNull LocalizedText example) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code id} is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StarterQuestion {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(question, "question");
        Objects.requireNonNull(hint, "hint");
        Objects.requireNonNull(example, "example");
        if (id.isBlank()) {
            throw new IllegalArgumentException("The id is blank");
        }
    }
}
