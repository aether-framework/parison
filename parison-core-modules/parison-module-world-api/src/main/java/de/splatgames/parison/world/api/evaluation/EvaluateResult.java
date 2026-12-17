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

package de.splatgames.parison.world.api.evaluation;

import de.splatgames.parison.world.api.condition.Explanation;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The output of the action {@link de.splatgames.parison.world.api.WorldApi#EVALUATE}: the outcome and why.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param explanation the explanation; its {@link Explanation#truth()} is the outcome
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record EvaluateResult(@NotNull Explanation explanation) {

    /**
     * Validates the component.
     *
     * @throws NullPointerException if {@code explanation} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EvaluateResult {
        Objects.requireNonNull(explanation, "explanation");
    }
}
