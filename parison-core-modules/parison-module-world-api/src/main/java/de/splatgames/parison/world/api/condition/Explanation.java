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

package de.splatgames.parison.world.api.condition;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Why a condition came out as it did, in the shape of the condition.
 *
 * <p>The explanation of {@link Condition.All} and {@link Condition.Any} has one part per condition they combine, in
 * their order; that of {@link Condition.Not} has one part; that of a {@link Condition.Term} has none and names the
 * term. Every node carries its truth and a sentence for the person, so the editor can show which part of "on weekdays
 * and not in winter" decided the outcome.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param truth  the outcome of this node
 * @param reason why, in the person's words
 * @param term   the term's id for a term, empty for all, any and not
 * @param parts  the explanations of the combined conditions, in order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Explanation(@NotNull Truth truth,
                          @NotNull LocalizedText reason,
                          @NotNull Optional<String> term,
                          @NotNull @Unmodifiable List<Explanation> parts) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a part is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Explanation {
        Objects.requireNonNull(truth, "truth");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(term, "term");
        parts = List.copyOf(parts);
    }
}
