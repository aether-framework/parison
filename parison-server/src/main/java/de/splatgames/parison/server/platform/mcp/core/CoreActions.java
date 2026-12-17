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
package de.splatgames.parison.server.platform.mcp.core;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.modules.action.ActionRunner;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Runs module actions for a core tool, as one unit, the way a module's own agent tool runs them.
 *
 * <p>Some writes belong to a module's code: a new character gets its unique export key from the character module's
 * creation action, and a character's name lives in a translation row the module's text action keeps linked. A core
 * tool that makes such a write runs that action here, under the agent's access and as the module itself, and gets
 * the edits the action produced; the tool then applies them through
 * {@link ToolEditRouter#applyUnit(de.splatgames.parison.server.common.actor.Actor, java.util.UUID,
 * de.splatgames.parison.server.workspace.project.permission.EffectiveAccess, List, Set, boolean, String,
 * de.splatgames.parison.server.platform.mcp.tool.Cancellation)}, so routing to suggestions, all-or-nothing,
 * history and attribution are the same as for every agent write.
 *
 * <p>Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CoreActions {

    /**
     * Logs actions that broke.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(CoreActions.class);

    /**
     * Runs actions; absent where actions are not wired.
     */
    @NotNull
    private final ObjectProvider<ActionRunner> runner;

    /**
     * Creates the runner.
     *
     * @param runner runs actions; absent where actions are not wired
     * @throws NullPointerException if {@code runner} is {@code null}
     */
    public CoreActions(@NotNull final ObjectProvider<ActionRunner> runner) {
        this.runner = Objects.requireNonNull(runner, "runner");
    }

    /**
     * Runs steps that each run actions of one module, together, and returns what they produced.
     *
     * <p>The actions run as the module, so a module may run its own actions and those of the modules it depends on.
     * Nothing is applied here.
     *
     * @param call    the tool call, for the agent
     * @param project the project with the agent's access
     * @param module  the module whose actions run
     * @param steps   the steps, in order
     * @return what the actions produced, or the sentence that says why they did not run
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Ran run(@NotNull final CoreToolCall call,
                   @NotNull final ProjectReach project,
                   @NotNull final ModuleId module,
                   @NotNull final List<Step> steps) {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(steps, "steps");
        final ActionRunner actions = this.runner.getIfAvailable();
        if (actions == null) {
            return Ran.failed("Module actions are not available on this server, so nothing was changed.");
        }
        try (ActionRunner.ToolActions nested = actions.forTool(project.projectId(), project.access(), call.actor(),
                module)) {
            try {
                for (final Step step : steps) {
                    step.run(nested);
                }
            } catch (final ActionFailure refused) {
                return Ran.failed(nested.fault().orElse(withNothingChanged(refused.getMessage())));
            } catch (final RuntimeException broken) {
                if (nested.fault().isPresent()) {
                    return Ran.failed(nested.fault().get());
                }
                LOG.warn("An action of the module {} failed for a core tool", module, broken);
                return Ran.failed("An action of the module " + module + " failed while it ran. This is a fault of "
                        + "the module, not of your request; nothing was changed.");
            }
            if (nested.fault().isPresent()) {
                return Ran.failed(nested.fault().get());
            }
            return new Ran(null, nested.produced(module, List.of()), nested.followed());
        }
    }

    /**
     * Ends a refusal with the promise that nothing was changed, unless it says so already.
     *
     * @param message the refusal, or {@code null}
     * @return the sentence
     */
    @NotNull
    private static String withNothingChanged(@Nullable final String message) {
        final String text = Objects.requireNonNullElse(message, "The module refused the write.").strip();
        return text.contains("othing was") ? text : text + (text.endsWith(".") ? "" : ".") + " Nothing was changed.";
    }

    /**
     * One step of a unit: it runs actions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Step {

        /**
         * Runs the step's actions.
         *
         * @param actions runs actions inside the unit
         * @throws ActionFailure if an action refuses; nothing of the unit is applied
         */
        void run(@NotNull final ActionRunner.ToolActions actions) throws ActionFailure;
    }

    /**
     * What a unit of actions produced.
     *
     * @param failure  the sentence that says why the unit did not run, or {@code null} if it ran
     * @param produced the edits the actions produced, in order, each with the module it belongs to
     * @param followed the documents whose owned rows follow them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ran(@Nullable String failure,
                      @NotNull @Unmodifiable List<ToolEditRouter.Produced> produced,
                      @NotNull @Unmodifiable Set<DocumentRef> followed) {

        /**
         * Copies the collections.
         *
         * @throws NullPointerException if a collection or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Ran {
            produced = List.copyOf(produced);
            followed = Set.copyOf(followed);
        }

        /**
         * Returns a unit that did not run.
         *
         * @param sentence why
         * @return the result
         */
        @NotNull
        static Ran failed(@NotNull final String sentence) {
            return new Ran(sentence, List.of(), Set.of());
        }
    }
}
