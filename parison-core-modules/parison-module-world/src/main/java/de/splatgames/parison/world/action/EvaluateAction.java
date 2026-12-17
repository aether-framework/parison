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

package de.splatgames.parison.world.action;

import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionProvider;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.evaluation.EvaluateRequest;
import de.splatgames.parison.world.api.evaluation.EvaluateResult;
import de.splatgames.parison.world.api.situation.Situation;
import de.splatgames.parison.world.service.WorldService;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Runs {@link WorldApi#EVALUATE}: evaluates a condition with the project's world and returns the explanation.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EvaluateAction implements ActionProvider<EvaluateRequest, EvaluateResult> {

    /**
     * Creates the action.
     */
    public EvaluateAction() {
        // Stateless.
    }

    /**
     * Evaluates the request's condition.
     *
     * <p>The world service carries the terms of the active modules; where the call offers none, the world's own
     * terms decide and the others are unknown.
     *
     * @param call the call with the request
     * @return the explanation
     */
    @NotNull
    @Override
    public EvaluateResult run(@NotNull final ActionCall<EvaluateRequest> call) {
        final EvaluateRequest request = call.input();
        final World world = call.services().find(WorldApi.WORLD_SERVICE)
                .orElseGet(() -> WorldService.of(WorldService.settingsOf(call.documents()), Extensions.none()));
        final Situation base = world.situation(request.time().orElseGet(() -> new GameTime(0,
                world.settings().calendar().day().start())));
        final Map<String, Boolean> flags = new LinkedHashMap<>(base.flags());
        flags.putAll(request.flags());
        final Map<String, VariableValue> variables = new LinkedHashMap<>(base.variables());
        variables.putAll(request.variables());
        final Map<String, String> inputs = new LinkedHashMap<>(base.inputs());
        inputs.putAll(request.inputs());
        final Situation situation = new Situation(base.minute(), base.weekday(), base.period(), base.dayOfPeriod(),
                flags, variables, inputs);
        return new EvaluateResult(world.evaluate(request.condition(), situation, ConditionScope.EMPTY));
    }
}
