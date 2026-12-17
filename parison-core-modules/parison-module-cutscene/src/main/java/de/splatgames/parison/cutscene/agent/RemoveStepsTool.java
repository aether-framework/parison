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


package de.splatgames.parison.cutscene.agent;

import de.splatgames.parison.cutscene.agent.SceneAgents.ChangedScene;
import de.splatgames.parison.cutscene.agent.SceneAgents.RemoveSteps;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Takes steps out of a scene. A step that another step that stays still refers to, by starting with it, after it or
 * inside one of its outcomes, is not taken out: the call is refused and says which, so no step is left pointing at
 * nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RemoveStepsTool implements ToolProvider<RemoveSteps, ChangedScene> {

    /**
     * Creates the tool.
     */
    RemoveStepsTool() {
        // Nothing to set up.
    }

    /**
     * Takes the steps out.
     *
     * @param call the call
     * @return the version now
     * @throws ToolFailure if the scene or a step is not there, the version is not the scene's, or a step that stays
     *                     refers to one that goes
     */
    @NotNull
    @Override
    public ToolResult<ChangedScene> call(@NotNull final ToolCall<RemoveSteps> call) throws ToolFailure {
        final RemoveSteps input = call.input();
        return StepChange.apply(call, input.scene(), input.version(), before -> {
            final Set<String> going = new HashSet<>(input.steps());
            final Set<String> there = new HashSet<>();
            before.forEach(step -> there.add(step.id()));
            for (final String id : going) {
                if (!there.contains(id)) {
                    throw new ToolFailure("Nothing was written: the scene has no step " + id);
                }
            }
            final List<SceneStep> staying = before.stream().filter(step -> !going.contains(step.id())).toList();
            for (final SceneStep step : staying) {
                for (final String target : targets(step)) {
                    if (going.contains(target)) {
                        throw new ToolFailure("Nothing was written: the step " + step.id() + " refers to the step "
                                + target + ", which would go; take them out together or move the step first");
                    }
                }
            }
            return staying;
        });
    }

    /**
     * Returns the steps a step refers to.
     *
     * @param step the step
     * @return their ids
     */
    @NotNull
    private static List<String> targets(@NotNull final SceneStep step) {
        final List<String> targets = new ArrayList<>();
        step.start().with().ifPresent(targets::add);
        step.start().after().ifPresent(targets::add);
        step.inside().ifPresent(inside -> targets.add(inside.step()));
        return targets;
    }
}
