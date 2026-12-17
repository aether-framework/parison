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

package de.splatgames.parison.world.api.extension;

import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.FactKey;
import de.splatgames.parison.world.api.effect.FactValue;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The plain {@link TermContext}.
 *
 * @param situation the situation
 * @param settings  the world settings
 * @param subject   the subject
 * @param params    the parameters
 * @param scope     the scope
 * @param services  the services
 * @param moment    the moment the situation belongs to, or empty for a situation alone
 * @author Erik Pförtner
 * @since 0.1.0
 */
record HeldTermContext(@NotNull Situation situation,
                       @NotNull WorldSettings settings,
                       @NotNull Subject subject,
                       @NotNull @Unmodifiable Map<String, JsonNode> params,
                       @NotNull ConditionScope scope,
                       @NotNull Services services,
                       @NotNull Optional<WorldMoment> moment) implements TermContext {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    HeldTermContext {
        Objects.requireNonNull(situation, "situation");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(services, "services");
        Objects.requireNonNull(moment, "moment");
    }

    /**
     * Returns what the moment knows about a fact.
     *
     * @param key the fact
     * @return what is known; nothing without a moment
     */
    @NotNull
    @Override
    public FactValue fact(@NotNull final FactKey key) {
        return this.moment.map(known -> known.fact(key)).orElseGet(() -> FactValue.notKnown(key));
    }

    /**
     * Returns a variable's value, unless a change left it unknown: its start value would be a guess then.
     *
     * @param id the variable's stable id
     * @return the value, or empty
     */
    @NotNull
    @Override
    public Optional<VariableValue> variable(@NotNull final String id) {
        return this.moment.isEmpty() || this.moment.get().isResolved(id) ? TermContext.super.variable(id)
                : Optional.empty();
    }
}
