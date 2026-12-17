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

package de.splatgames.parison.server.platform.modules.action.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The bodies of {@code POST /api/v1/projects/{projectId}/modules/{module}/actions/{name}}: what a module's browser code
 * sends to run one of its module's actions, and what comes back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.modules.action.web.v1.ActionController
 */
public final class ActionViews {

    /**
     * Prevents instantiation; the class only holds the views.
     */
    private ActionViews() {
    }

    /**
     * A request to run an action.
     *
     * <p>Instances are immutable and thread-safe as long as nobody changes the input node.
     *
     * @param version the version of the action the browser code was built against
     * @param input   the input, an object that fits the action's input record; {@code null} counts as an empty object
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A request to run a module action.")
    public record Run(
            @Schema(description = "The version of the action the browser code was built against. An action the "
                    + "module now serves at another version is refused, so old browser code never runs new server "
                    + "code with an input it did not mean.", example = "1", minimum = "1")
            int version,
            @Schema(description = "The input: a JSON object that fits the action's input record. Missing or null "
                    + "counts as an empty object.", nullable = true)
            @Nullable JsonNode input) {
    }

    /**
     * What a finished action returns.
     *
     * <p>Instances are immutable and thread-safe as long as nobody changes the output node.
     *
     * @param output the output, an object that fits the action's output record
     * @param stored how many edits the action and its nested actions stored, together, under the person
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "What a module action returned, after every change it made was stored.")
    public record Answer(
            @Schema(description = "The output: a JSON object that fits the action's output record.")
            @NotNull JsonNode output,
            @Schema(description = "How many changes the action and the actions it ran stored together, in one "
                    + "step of the history, under the person who ran it.", example = "2", minimum = "0")
            int stored) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code output} is {@code null}
         * @throws IllegalArgumentException if {@code stored} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Answer {
            Objects.requireNonNull(output, "output");
            if (stored < 0) {
                throw new IllegalArgumentException("stored is negative");
            }
        }
    }
}
