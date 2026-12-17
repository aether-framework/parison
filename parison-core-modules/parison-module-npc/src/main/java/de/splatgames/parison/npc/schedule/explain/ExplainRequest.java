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

import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Asks why a character follows the plan it follows on a game day.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the character's document id
 * @param day       the game day
 * @param flags     the flags assumed to be set or cleared, by flag id
 * @param variables the variables assumed, by variable id
 * @param inputs    the variant inputs assumed, by dimension
 * @param language  the language of the answer, such as {@code en}, {@code de} or {@code ja}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExplainRequest(@ToolField(value = "The character document id", maxLength = 64)
                             @NotNull String character,
                             long day,
                             @NotNull @Unmodifiable Map<String, Boolean> flags,
                             @NotNull @Unmodifiable Map<String, VariableValue> variables,
                             @NotNull @Unmodifiable Map<String, String> inputs,
                             @ToolField(value = "The language of the answer: en, de or ja", maxLength = 35)
                             @NotNull String language) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if an assumption is not valid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExplainRequest {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(language, "language");
        final Assumptions checked = new Assumptions(flags, variables, inputs);
        flags = checked.flags();
        variables = checked.variables();
        inputs = checked.inputs();
    }

    /**
     * Returns a request without assumptions.
     *
     * @param character the character's document id
     * @param day       the game day
     * @param language  the language of the answer
     * @return the request
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ExplainRequest of(@NotNull final String character, final long day, @NotNull final String language) {
        return new ExplainRequest(character, day, Map.of(), Map.of(), Map.of(), language);
    }

    /**
     * Returns the assumptions of the request.
     *
     * @return the flags, variables and inputs assumed
     */
    @NotNull
    @Contract(pure = true)
    public Assumptions assumptions() {
        return new Assumptions(this.flags, this.variables, this.inputs);
    }
}
