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

package de.splatgames.parison.npc.schedule.explain;

import de.splatgames.parison.world.api.condition.Truth;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * One line of the answer to "why this plan today", in reading order; its depth places it under the line before it
 * with a smaller depth.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param depth how deep the line sits: 0 for the day, 1 for its steps, more for their parts
 * @param kind  what the line is about
 * @param truth for a plan set, plan or condition, whether it held; empty otherwise
 * @param text  the line in the requested language
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExplainLine(int depth,
                          @NotNull ExplainStep.Kind kind,
                          @NotNull Optional<Truth> truth,
                          @NotNull String text) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code depth} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExplainLine {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(truth, "truth");
        Objects.requireNonNull(text, "text");
        if (depth < 0) {
            throw new IllegalArgumentException("A line's depth is 0 or more, not " + depth);
        }
    }
}
