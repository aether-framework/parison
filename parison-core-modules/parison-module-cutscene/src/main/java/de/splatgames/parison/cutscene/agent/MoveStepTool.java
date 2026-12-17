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
import de.splatgames.parison.cutscene.agent.SceneAgents.MoveStep;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Moves one step of a scene to another place in the order. The steps themselves, their words and their timing are not
 * touched: a move stays within the step's place, such as an outcome of a step, and never lets a step start with or
 * after a step that then comes after it; such a move is refused and changes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MoveStepTool implements ToolProvider<MoveStep, ChangedScene> {

    /**
     * Creates the tool.
     */
    MoveStepTool() {
        // Nothing to set up.
    }

    /**
     * Moves the step.
     *
     * @param call the call
     * @return the version now
     * @throws ToolFailure if the scene or a step is not there, the version is not the scene's, the step it follows is
     *                     in another place, or the move would let a step start with or after a later one
     */
    @NotNull
    @Override
    public ToolResult<ChangedScene> call(@NotNull final ToolCall<MoveStep> call) throws ToolFailure {
        final MoveStep input = call.input();
        return StepChange.apply(call, input.scene(), input.version(), before -> {
            final SceneStep moved = find(before, input.step());
            final List<SceneStep> rest = new ArrayList<>(before);
            rest.remove(moved);
            int at = 0;
            if (input.after().isPresent()) {
                final int index = indexOf(rest, input.after().get());
                if (index < 0) {
                    throw new ToolFailure("Nothing was written: the scene has no step " + input.after().get()
                            + " to put it after");
                }
                if (!rest.get(index).inside().equals(moved.inside())) {
                    throw new ToolFailure("Nothing was written: the step " + input.after().get() + " is in another "
                            + "place of the scene than " + moved.id() + ", such as in an outcome of a step, and a "
                            + "move keeps a step in its place");
                }
                at = index + 1;
            }
            rest.add(at, moved);
            keepsStarts(before, rest, moved.id());
            return rest;
        });
    }

    /**
     * Refuses a move that lets a step start with or after a step that then comes after it, where it came before. Only
     * the starts of the moved step and of the steps that start with or after it can change that way.
     *
     * @param before the steps before the move
     * @param after  the steps after the move
     * @param moved  the id of the moved step
     * @throws ToolFailure if a start would point to a later step
     */
    private static void keepsStarts(@NotNull final List<SceneStep> before, @NotNull final List<SceneStep> after,
                                    @NotNull final String moved) throws ToolFailure {
        for (final SceneStep step : after) {
            final StepStart start = step.start();
            final Optional<String> anchor = start.with().or(start::after);
            if (anchor.isEmpty() || !(step.id().equals(moved) || anchor.get().equals(moved))) {
                continue;
            }
            final int was = indexOf(before, anchor.get());
            final int is = indexOf(after, anchor.get());
            if (was >= 0 && was < indexOf(before, step.id()) && is > indexOf(after, step.id())) {
                throw new ToolFailure("Nothing was written: the step " + step.id() + " starts "
                        + (start.with().isPresent() ? "with" : "after") + " the step " + anchor.get()
                        + ", which would then come after it. Change when " + step.id() + " starts first, or move "
                        + "it too");
            }
        }
    }

    /**
     * Finds a step.
     *
     * @param steps the steps
     * @param id    the id
     * @return the step
     * @throws ToolFailure if there is none
     */
    @NotNull
    private static SceneStep find(@NotNull final List<SceneStep> steps, @NotNull final String id)
            throws ToolFailure {
        return steps.stream().filter(step -> step.id().equals(id)).findFirst()
                .orElseThrow(() -> new ToolFailure("Nothing was written: the scene has no step " + id));
    }

    /**
     * Returns where a step is.
     *
     * @param steps the steps
     * @param id    the id
     * @return the index, or -1
     */
    private static int indexOf(@NotNull final List<SceneStep> steps, @NotNull final String id) {
        for (int index = 0; index < steps.size(); index++) {
            if (steps.get(index).id().equals(id)) {
                return index;
            }
        }
        return -1;
    }
}
