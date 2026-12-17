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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The answer to "why this plan today" as lines in reading order.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param lines the lines, the day first, each step followed by its parts
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExplainResult(@NotNull @Unmodifiable List<ExplainLine> lines) {

    /**
     * Copies the components.
     *
     * @throws NullPointerException if {@code lines} is {@code null} or holds {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExplainResult {
        lines = List.copyOf(lines);
    }

    /**
     * Flattens an explanation into lines in a language.
     *
     * @param step     the explanation
     * @param language the language, such as {@code en}, {@code de} or {@code ja}
     * @return the lines, depth first
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ExplainResult of(@NotNull final ExplainStep step, @NotNull final String language) {
        Objects.requireNonNull(language, "language");
        final List<ExplainLine> lines = new ArrayList<>();
        flatten(Objects.requireNonNull(step, "step"), 0, language, lines);
        return new ExplainResult(lines);
    }

    /**
     * Adds a step and its parts as lines.
     *
     * @param step     the step
     * @param depth    its depth
     * @param language the language
     * @param lines    where to add
     */
    private static void flatten(@NotNull final ExplainStep step, final int depth, @NotNull final String language,
                                @NotNull final List<ExplainLine> lines) {
        lines.add(new ExplainLine(depth, step.kind(), step.truth(), step.text().in(language)));
        for (final ExplainStep part : step.parts()) {
            flatten(part, depth + 1, language, lines);
        }
    }
}
