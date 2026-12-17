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

package de.splatgames.parison.server.platform.mcp.tool;

import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.Actions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.document.guard.DocumentChange;
import de.splatgames.parison.server.content.document.guard.WriteRefused;
import de.splatgames.parison.server.platform.mcp.audit.AgentCall;
import de.splatgames.parison.server.platform.mcp.audit.AgentCalls;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.platform.mcp.tool.edit.EditApplication;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.modules.action.ActionRunner;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTool;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs one tool call of an agent from start to end.
 *
 * <h2>Steps</h2>
 * <ol>
 *   <li>The connection's call budget takes the call.</li>
 *   <li>The tool is looked up among those the connection may use now ({@link HostToolRegistry}); a tool outside
 *       the grant is unknown to the agent, as it is in the list.</li>
 *   <li>For a module's tool, the {@code project} argument must name a project the tool may run in for this
 *       connection; the agent is told which ones it may use and where its person widens the grant.</li>
 *   <li>The arguments without {@code project} are decoded into the tool's input record. The protocol layer has
 *       already checked them against the published schema; decoding refuses anything the schema let through and the
 *       record does not take, with a sentence naming the field, before the tool runs.</li>
 *   <li>The tool runs on the request's thread with a {@link HostToolCall}: it reads the project as the agent may
 *       and records edits. It may run actions of its own module and of the modules it depends on
 *       ({@link ActionRunner#forTool}); their edits are kept, each with the module that produced it, in their place
 *       among the tool's own. A {@link ToolFailure} becomes a failure with the tool's own sentence; any other
 *       exception is contained, logged and reported as a failure of the module. An action that failed as a module's
 *       fault spoils the whole call, even when the tool caught it.</li>
 *   <li>A reading tool may return no edits, also none through its actions, and no edit may need more than the
 *       tool's declared intent; either is a fault of the module, and nothing is written.</li>
 *   <li>A result larger than the installation allows ({@link CallBudgets#oversized}) is refused with a sentence
 *       that asks the agent to narrow its request, before anything is written.</li>
 *   <li>The tool's edits and those of its actions are routed and applied by {@link ToolEditRouter}, as one unit
 *       checked edit by edit against the module that produced it, stored or suggested as the connection and the
 *       tool's result ask.</li>
 *   <li>The call is written to the call log, whatever its outcome.</li>
 * </ol>
 *
 * <p>Every failure is a {@link ToolOutcome} with {@link ToolOutcome#error()} set and a plain sentence the model can
 * act on; the dispatcher throws only for an actor who is not an agent. Each call gets an id of its own, carried by
 * the {@link Actor} the tool's edits are written as, so the history groups a call's edits and an undo can find them.
 *
 * <p>Thread-safe; a call runs on its request's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HostToolDispatcher implements ToolDispatcher {

    /**
     * The method name the call log records.
     */
    @NotNull
    public static final String METHOD = "tools/call";

    /**
     * The most refused values a refusal names.
     */
    private static final int NAMED = 5;

    /**
     * Logs contained failures.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(HostToolDispatcher.class);

    /**
     * The actions of a tool on a server without an action runner: every one is refused.
     */
    @NotNull
    private static final Actions NO_ACTIONS = new NoActions();

    /**
     * Finds the tool.
     */
    @NotNull
    private final HostToolRegistry registry;

    /**
     * Opens module calls.
     */
    @NotNull
    private final ModuleCalls calls;

    /**
     * Routes and applies edits.
     */
    @NotNull
    private final ToolEditRouter router;

    /**
     * Keeps connections within their call budget.
     */
    @NotNull
    private final CallBudgets budgets;

    /**
     * Logs calls, when installed.
     */
    @NotNull
    private final ObjectProvider<AgentCalls> log;

    /**
     * Runs the actions a module's tool runs, when installed.
     */
    @NotNull
    private final ObjectProvider<ActionRunner> actions;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Writes structured results as text.
     */
    @NotNull
    private final JsonMapper json;

    /**
     * Creates the dispatcher.
     *
     * @param registry finds the tool
     * @param calls    opens module calls
     * @param router   routes and applies edits
     * @param budgets  keeps connections within their call budget
     * @param log      logs calls
     * @param actions  runs the actions a module's tool runs; without one, a tool's actions are refused
     * @param clock    tells the time
     * @param json     writes structured results as text
     * @throws NullPointerException if an argument is {@code null}
     */
    public HostToolDispatcher(@NotNull final HostToolRegistry registry,
                              @NotNull final ModuleCalls calls,
                              @NotNull final ToolEditRouter router,
                              @NotNull final CallBudgets budgets,
                              @NotNull final ObjectProvider<AgentCalls> log,
                              @NotNull final ObjectProvider<ActionRunner> actions,
                              @NotNull final Clock clock,
                              @NotNull final JsonMapper json) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.calls = Objects.requireNonNull(calls, "calls");
        this.router = Objects.requireNonNull(router, "router");
        this.budgets = Objects.requireNonNull(budgets, "budgets");
        this.log = Objects.requireNonNull(log, "log");
        this.actions = Objects.requireNonNull(actions, "actions");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.json = Objects.requireNonNull(json, "json");
    }

    /**
     * Runs one call, as the type describes.
     *
     * @param actor        the agent
     * @param name         the tool's published name
     * @param arguments    the arguments; JSON {@code null} or a missing node is read as no arguments
     * @param cancellation tells whether the client went away
     * @return the outcome
     * @throws IllegalArgumentException if {@code actor} is not an agent
     * @throws NullPointerException     if an argument is {@code null}
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final Actor actor,
                            @NotNull final String name,
                            @NotNull final JsonNode arguments,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(cancellation, "cancellation");
        if (actor.agent() == null) {
            throw new IllegalArgumentException("Only agents call tools");
        }
        final Instant started = this.clock.instant();
        final Actor acting = new Actor(actor.person(), actor.agent().withCall(UUID.randomUUID()));
        Ran ran;
        try {
            ran = this.run(acting, name, arguments.isObject() ? arguments : JsonNodeFactory.instance.objectNode(),
                    cancellation);
        } catch (final WriteRefused refused) {
            LOG.debug("A tool call of an agent was refused by the rules of who may change what", refused);
            ran = new Ran(failure(refusal(refused)), null, "refused");
        } catch (final RuntimeException failure) {
            LOG.error("A tool call of an agent failed inside Parison", failure);
            ran = new Ran(failure("Parison could not run the tool " + name + "; nothing was changed."), null,
                    "failed");
        }
        this.record(acting, name, ran, started);
        return ran.outcome;
    }

    /**
     * Runs the call's steps.
     *
     * @param actor        the agent with the call's id
     * @param name         the published name
     * @param arguments    the arguments, a JSON object
     * @param cancellation tells whether the client went away
     * @return the outcome with the project and the outcome's name for the log
     */
    @NotNull
    private Ran run(@NotNull final Actor actor,
                    @NotNull final String name,
                    @NotNull final JsonNode arguments,
                    @NotNull final Cancellation cancellation) {
        final Optional<String> budget = this.budgets.takeCall(Objects.requireNonNull(actor.agent()).connectionId());
        if (budget.isPresent()) {
            return new Ran(failure(budget.get()), null, "limited");
        }
        final Optional<PublishedTool> found = this.registry.resolve(actor, name);
        if (found.isEmpty()) {
            return new Ran(failure("There is no tool " + name + " this agent may use. Its person decides on the "
                    + "Agents page in Parison which projects, modules and actions the agent may use."), null,
                    "unknown");
        }
        final PublishedTool tool = found.get();
        if (tool.core() != null) {
            final ToolOutcome outcome = tool.core().call(new CoreToolCall(actor, arguments,
                    tool.projects().stream().map(ProjectReach::projectId).toList(), cancellation));
            final Optional<String> oversized = outcome.error() ? Optional.empty()
                    : this.budgets.oversized(outcome.text().length());
            if (oversized.isPresent()) {
                if (outcome.edits().stored() + outcome.edits().suggested() > 0) {
                    final ObjectNode done = this.made(outcome);
                    return new Ran(new ToolOutcome(false, done, this.text(done), outcome.edits()), null,
                            "oversized");
                }
                return new Ran(new ToolOutcome(true, null, oversized.get(), outcome.edits()), null, "oversized");
            }
            return new Ran(outcome, null, outcome.error() ? "refused" : "ok");
        }
        final ModuleTool<?, ?> module = Objects.requireNonNull(tool.module(), "module");
        final JsonNode project = arguments.get(HostToolRegistry.PROJECT);
        final Optional<ProjectReach> where = tool.projects().stream()
                .filter(reach -> project != null && project.isString()
                        && reach.projectId().toString().equalsIgnoreCase(project.asString()))
                .findFirst();
        if (where.isEmpty()) {
            return new Ran(failure("This agent may not use " + name + " in the project " + (project == null
                    ? "(none named)" : project.toString()) + ". It may use it in: " + String.join("; ",
                    tool.projects().stream().map(reach -> reach.name() + " (" + reach.projectId() + ")").toList())
                    + ". Its person can widen the agent's projects on the Agents page in Parison."), null,
                    "refused");
        }
        final ObjectNode input = arguments.deepCopy() instanceof final ObjectNode copy ? copy
                : JsonNodeFactory.instance.objectNode();
        input.remove(HostToolRegistry.PROJECT);
        String reason = null;
        if (HostToolRegistry.takesReason(module)) {
            final JsonNode given = input.remove(HostToolRegistry.REASON);
            if (given != null && !given.isNull() && !given.isString()) {
                return new Ran(failure("The reason of " + name + " is one line of text; nothing was changed."),
                        where.get().projectId(), "invalid");
            }
            reason = given == null || given.isNull() ? null : given.asString();
        }
        return this.runModule(actor, module, where.get(), input, reason, cancellation);
    }

    /**
     * Runs a module's tool in one project.
     *
     * @param <I>          the input record
     * @param <O>          the output record
     * @param actor        the agent with the call's id
     * @param tool         the tool
     * @param where        the project, reached by the connection
     * @param arguments    the arguments without {@code project} and the host's {@code reason}
     * @param reason       the agent's reason for the people who review the call's suggestions, or {@code null}
     * @param cancellation tells whether the client went away
     * @return the outcome
     */
    @NotNull
    private <I extends Record, O extends Record> Ran runModule(@NotNull final Actor actor,
                                                               @NotNull final ModuleTool<I, O> tool,
                                                               @NotNull final ProjectReach where,
                                                               @NotNull final JsonNode arguments,
                                                               @Nullable final String reason,
                                                               @NotNull final Cancellation cancellation) {
        final UUID projectId = where.projectId();
        final String moduleId = tool.module().id().value();
        final String name = tool.registered().name();
        final I input;
        try {
            input = tool.input(arguments);
        } catch (final IllegalArgumentException malformed) {
            return new Ran(failure(Objects.requireNonNullElse(malformed.getMessage(), "The arguments of " + name
                    + " do not fit its input.")), projectId, "invalid");
        }
        final ToolResult<O> result;
        final JsonNode structured;
        final List<ToolEditRouter.Produced> produced;
        final Set<DocumentRef> followed = new HashSet<>();
        final ActionRunner runner = this.actions.getIfAvailable();
        try (ModuleCall call = this.calls.open(where.access(), actor, projectId, tool.module().id());
             ActionRunner.ToolActions nested = runner == null ? null
                     : runner.forTool(projectId, where.access(), actor, tool.module().id())) {
            final HostToolCall<I> host = new HostToolCall<>(input, call, nested == null ? NO_ACTIONS : nested);
            if (nested != null) {
                nested.watch(host::recorded);
            }
            try {
                result = tool.definition().provider().call(host);
            } catch (final ToolFailure refused) {
                if (nested != null && nested.fault().isPresent()) {
                    return new Ran(failure(nested.fault().get()), projectId, "failed");
                }
                return new Ran(failure(refused.getMessage()), projectId, "refused");
            } catch (final RuntimeException broken) {
                if (nested != null && nested.fault().isPresent()) {
                    return new Ran(failure(nested.fault().get()), projectId, "failed");
                }
                LOG.warn("The tool {} of the module {} failed", name, moduleId, broken);
                return new Ran(moduleFault(moduleId, name, "failed while it ran"), projectId, "failed");
            }
            if (nested != null && nested.fault().isPresent()) {
                return new Ran(failure(nested.fault().get()), projectId, "failed");
            }
            if (result == null) {
                return new Ran(moduleFault(moduleId, name, "returned nothing"), projectId, "failed");
            }
            try {
                structured = result.output() == null ? null : tool.output(result.output());
            } catch (final IllegalArgumentException unfit) {
                LOG.warn("The tool {} of the module {} returned an output that does not fit its schema", name,
                        moduleId, unfit);
                return new Ran(moduleFault(moduleId, name, "returned a result that does not fit its own schema"),
                        projectId, "failed");
            }
            produced = nested == null ? own(moduleId, result.edits())
                    : nested.produced(tool.module().id(), result.edits());
            followed.addAll(host.edits().followed());
            if (nested != null) {
                followed.addAll(nested.followed());
            }
        }
        final ToolIntent intent = tool.registered().intent();
        for (final ToolEditRouter.Produced edit : produced) {
            if (!intent.includes(edit.edit().intent())) {
                return new Ran(moduleFault(moduleId, name, intent == ToolIntent.READ
                        ? "is a reading tool and returned changes" : "returned a change beyond what it declares it "
                        + "does (" + edit.edit().intent().name().toLowerCase(Locale.ROOT) + ")"),
                        projectId, "failed");
            }
        }
        final String text = structured == null ? Objects.requireNonNull(result.text()) : this.text(structured);
        final Optional<String> oversized = this.budgets.oversized(text.length());
        if (oversized.isPresent()) {
            return new Ran(failure(oversized.get() + (produced.isEmpty() ? "" : " Nothing was changed.")),
                    projectId, "oversized");
        }
        final EditApplication applied = this.router.applyUnit(actor, projectId, where.access(), produced, followed,
                result.suggested(), reason, cancellation);
        if (!applied.complete()) {
            return new Ran(new ToolOutcome(true, null, Objects.requireNonNull(applied.sentence()), applied.edits()),
                    projectId, applied.edits().stored() + applied.edits().suggested() > 0 ? "partial" : "refused");
        }
        return new Ran(new ToolOutcome(false, structured, text, applied.edits()), projectId, "ok");
    }

    /**
     * The longest text of a top-level value that a confirmation keeps from an answer too large to send.
     */
    private static final int CONFIRMATION_VALUE = 200;

    /**
     * Confirms a write whose answer is too large to send.
     *
     * <p>The write is done, so the agent must not take the answer for a failure and call again: that would make the
     * change twice. The confirmation keeps the answer's short top-level values, such as the id of what was written,
     * and says how to read the rest back.
     *
     * @param outcome the core tool's outcome, which wrote and is too large
     * @return the small confirmation
     */
    @NotNull
    private ObjectNode made(@NotNull final ToolOutcome outcome) {
        final ObjectNode done = JsonNodeFactory.instance.objectNode();
        done.put("done", true);
        final JsonNode structured = outcome.structured();
        if (structured instanceof final ObjectNode full) {
            for (final Map.Entry<String, JsonNode> field : full.properties()) {
                final JsonNode value = field.getValue();
                if (value.isValueNode() && !done.has(field.getKey())
                        && value.asString("").length() <= CONFIRMATION_VALUE) {
                    done.set(field.getKey(), value);
                }
            }
        }
        done.put("stored", outcome.edits().stored());
        done.put("suggested", outcome.edits().suggested());
        done.put("note", String.format(Locale.ROOT, "The changes of this call were made; do not call it again. "
                + "The full answer would have %,d characters, more than one answer may have on this server, so only "
                + "this confirmation is sent; read the result back in smaller pieces.", outcome.text().length()));
        return done;
    }

    /**
     * Writes a structured result as the text block clients show the model.
     *
     * @param structured the result
     * @return its JSON, with invisible format characters escaped
     */
    @NotNull
    private String text(@NotNull final JsonNode structured) {
        return FormatCharacters.escaped(this.json.writeValueAsString(structured));
    }

    /**
     * Records the call in the call log; a failure to log never fails the call.
     *
     * @param actor   the agent with the call's id
     * @param name    the published name
     * @param ran     what happened
     * @param started when the call began
     */
    private void record(@NotNull final Actor actor,
                        @NotNull final String name,
                        @NotNull final Ran ran,
                        @NotNull final Instant started) {
        final AgentCalls calls = this.log.getIfAvailable();
        if (calls == null) {
            return;
        }
        try {
            final Instant ended = this.clock.instant();
            calls.record(new AgentCall(Objects.requireNonNull(Objects.requireNonNull(actor.agent()).callId()),
                    actor.agent().connectionId(), actor.person().id(), actor.agent().clientId(), METHOD, name,
                    ran.projectId, ran.status, ran.outcome.edits(), Duration.between(started, ended).isNegative()
                    ? Duration.ZERO : Duration.between(started, ended), started));
        } catch (final RuntimeException failure) {
            LOG.warn("An agent's call could not be logged", failure);
        }
    }

    /**
     * Describes a write the rules of who may change what refused, for the agent.
     *
     * @param refused the refusal
     * @return the sentence, naming the first refused values
     */
    @NotNull
    static String refusal(@NotNull final WriteRefused refused) {
        final List<String> named = new ArrayList<>();
        for (final DocumentChange change : refused.refused()) {
            if (named.size() == NAMED) {
                named.add("and " + (refused.refused().size() - NAMED) + " more");
                break;
            }
            named.add(switch (change) {
                case final DocumentChange.Leaf leaf -> leaf.path().toString();
                case final DocumentChange.Part part -> "the part " + part.key().value() + (part.objectId() == null
                        ? "" : " (object " + part.objectId() + ")");
            });
        }
        return "This agent may not change " + String.join("; ", named) + " here. "
                + Objects.requireNonNullElse(refused.forAgent(), ToolEditRouter.FORBIDDEN);
    }

    /**
     * Returns a failure without edits.
     *
     * @param sentence what the agent reads
     * @return the outcome
     */
    @NotNull
    private static ToolOutcome failure(@NotNull final String sentence) {
        return new ToolOutcome(true, null, sentence, EditCount.NONE);
    }

    /**
     * Tags a tool's own edits with its module, for a call that ran no actions.
     *
     * @param moduleId the tool's module
     * @param edits    the tool's edits
     * @return the edits with their module
     */
    @NotNull
    private static List<ToolEditRouter.Produced> own(@NotNull final String moduleId, @NotNull final List<Edit> edits) {
        final List<ToolEditRouter.Produced> produced = new ArrayList<>(edits.size());
        for (final Edit edit : edits) {
            produced.add(new ToolEditRouter.Produced(moduleId, edit));
        }
        return produced;
    }

    /**
     * Returns a failure of a module's tool.
     *
     * @param moduleId the module
     * @param name     the tool's published name
     * @param what     what the tool did wrong
     * @return the outcome
     */
    @NotNull
    private static ToolOutcome moduleFault(@NotNull final String moduleId,
                                           @NotNull final String name,
                                           @NotNull final String what) {
        return failure("The tool " + name + " of the module " + moduleId + " " + what + ". This is a fault of the "
                + "module, not of the call; nothing was changed.");
    }

    /**
     * What one call came to.
     *
     * @param outcome   what the agent reads
     * @param projectId the project the call worked in, or {@code null} if it named none
     * @param status    the outcome's name in the call log
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Ran(@NotNull ToolOutcome outcome, @Nullable UUID projectId, @NotNull String status) {
    }

    /**
     * The actions of a tool on a server without an action runner: every one is refused with the reason.
     */
    private static final class NoActions implements Actions {

        /**
         * Creates the refusing actions.
         */
        private NoActions() {
            // Nothing to hold: every run is refused.
        }

        /**
         * Refuses the action.
         *
         * @param <I>   the input record
         * @param <O>   the output record
         * @param ref   the action
         * @param input the input
         * @return never
         * @throws ActionFailure always
         */
        @NotNull
        @Override
        public <I extends Record, O extends Record> O run(@NotNull final ActionRef<I, O> ref,
                                                          @NotNull final I input) throws ActionFailure {
            throw new ActionFailure("Actions cannot run on this server, so " + ref.name() + " of the module "
                    + ref.module() + " was not run.");
        }
    }
}
