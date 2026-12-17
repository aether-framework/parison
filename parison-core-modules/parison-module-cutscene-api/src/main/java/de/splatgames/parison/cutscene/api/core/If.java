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

package de.splatgames.parison.cutscene.api.core;

import de.splatgames.parison.world.api.condition.Condition;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link CoreSteps#IF} stores: what is asked. The steps that follow lie inside its outcomes
 * {@value #THEN} and {@value #ELSE}.
 *
 * @param when what is asked
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record If(@NotNull Condition when) {

    /**
     * The id of the outcome if the condition holds.
     */
    @NotNull
    public static final String THEN = "then";

    /**
     * The id of the outcome if the condition does not hold.
     */
    @NotNull
    public static final String ELSE = "else";

    /**
     * Checks the component.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public If {
        Objects.requireNonNull(when, "when");
    }
}
