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

package de.splatgames.parison.server.platform.modules.action;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.Actions;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.mcp.tool.edit.EditApplication;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.modules.action.dto.ActionViews;
import de.splatgames.parison.server.platform.modules.agent.ActiveDefinitions;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.IntSupplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * Runs a module action for a person: the action and every action it runs in turn form one unit, whose edits are stored
 * together under the person, by the person's own rights, or not at all.
 *
 * <p>A run goes through these steps:
 * <ol>
 *   <li>The module must be enabled in the project and visible to the person, the action must exist at the version the
 *       browser code was built against, and the input must fit its record; otherwise the request is refused before
 *       module code runs.</li>
 *   <li>The action's code runs on a thread of its own, with the documents its module may read for the person. It may
 *       run actions of its own module and of the modules it depends on; each nested action reads with its own
 *       module's documents, and its edits are recorded for its own module.</li>
 *   <li>When the code returns within the budget, the unit's edits go to the
 *       {@link ToolEditRouter#applyUnit edit router}, which checks every edit against the module that produced it and
 *       against the person's rights, and stores all of them in one transaction. A unit without edits opens no
 *       transaction at all.</li>
 * </ol>
 *
 * <p>Module code that throws, returns nothing or returns changes beyond what its action declares is the module's fault:
 * the failure is logged against the module and the person sees a sentence, and nothing changes, even when the
 * calling action caught the exception. A refusal the code throws as an {@link ActionFailure} reaches the person with
 * its sentence; a nested refusal that the calling action catches drops only that nested action's edits. Code that
 * outlives the budget is cut off and changes nothing.
 *
 * <p>Cutting off is cooperative, and the runner never interrupts module code: an interrupt that lands in a database or
 * file read closes the channel under the read, which breaks the embedded database for every request until the server
 * restarts. Instead the person gets their answer at the budget, the unit's edits are discarded, and the code's module
 * call ends: a read or service call already under way finishes cleanly, and the next use of its documents, services,
 * rights or nested actions is refused, so the code stops at its next step. Code that computes for a long time without
 * touching any of them keeps running until it ends. Such code keeps its slot until it really ends, and the
 * {@link Limits limits} bound how many runs
 * may be busy at once for one person in a project, in one project and on the whole server, so asking again and again
 * cannot pile up busy threads. A run beyond a limit is refused with {@code 429 Too Many Requests} and a sentence that
 * says which limit was reached, before any module code runs.
 *
 * <p>An agent's tool runs actions the same way through {@link #forTool}: the tool is the outermost caller, the same
 * module rules hold for what it may run, and the tool's own edits and those of the actions it ran form one unit that
 * the tool's dispatcher hands to the edit router, under the agent's rights and its connection's suggestion setting.
 *
 * <p>The runner is thread-safe; each run has its own state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ActionRunner {

    /**
     * The default budget of one run of module code.
     */
    @NotNull
    public static final Duration DEFAULT_BUDGET = Duration.ofSeconds(5);

    /**
     * The log.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ActionRunner.class);

    /**
     * The definitions of the active modules.
     */
    @NotNull
    private final ActiveDefinitions definitions;

    /**
     * Opens the calls module code reads through.
     */
    @NotNull
    private final ModuleCalls calls;

    /**
     * Computes a person's access to a project.
     */
    @NotNull
    private final Permissions permissions;

    /**
     * Stores a unit's edits.
     */
    @NotNull
    private final ToolEditRouter router;

    /**
     * The budget of one run of module code.
     */
    @NotNull
    private final Duration budget;

    /**
     * Makes the threads module code runs on, one virtual thread per run.
     */
    @NotNull
    private final ThreadFactory threads = Thread.ofVirtual().name("parison-action-", 0).factory();

    /**
     * Counts the runs that are busy, by person, by project and in all.
     */
    @NotNull
    private final Slots slots;

    /**
     * Creates the runner.
     *
     * @param definitions the definitions of the active modules
     * @param calls       opens the calls module code reads through
     * @param permissions computes a person's access to a project
     * @param router      stores a unit's edits
     * @param budget      how long module code may run, positive
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code budget} is not positive
     */
    public ActionRunner(@NotNull final ActiveDefinitions definitions,
                        @NotNull final ModuleCalls calls,
                        @NotNull final Permissions permissions,
                        @NotNull final ToolEditRouter router,
                        @NotNull final Duration budget) {
        this(definitions, calls, permissions, router, budget, Limits.DEFAULT);
    }

    /**
     * Creates the runner with limits of its own.
     *
     * @param definitions the definitions of the active modules
     * @param calls       opens the calls module code reads through
     * @param permissions computes a person's access to a project
     * @param router      stores a unit's edits
     * @param budget      how long module code may run, positive
     * @param limits      how many runs may be busy at once
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code budget} is not positive
     */
    public ActionRunner(@NotNull final ActiveDefinitions definitions,
                        @NotNull final ModuleCalls calls,
                        @NotNull final Permissions permissions,
                        @NotNull final ToolEditRouter router,
                        @NotNull final Duration budget,
                        @NotNull final Limits limits) {
        this.slots = new Slots(Objects.requireNonNull(limits, "limits"));
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.calls = Objects.requireNonNull(calls, "calls");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.router = Objects.requireNonNull(router, "router");
        this.budget = Objects.requireNonNull(budget, "budget");
        if (budget.isNegative() || budget.isZero()) {
            throw new IllegalArgumentException("The budget of an action must be positive");
        }
    }

    /**
     * Runs an action for a person and stores what it changed.
     *
     * @param projectId the project
     * @param module    the id of the module whose action runs
     * @param name      the action's name
     * @param version   the version of the action the browser code was built against
     * @param input     the input, an object that fits the action's input record; {@code null} counts as empty
     * @param person    the person who runs it
     * @return the action's output and how many edits were stored
     * @throws ApiException         404 if the project, the module or the action is unknown to the person or the module
     *                              is switched off; 409 if the action is at another version or its edits could not
     *                              be stored; 400 if the input does not fit; 422 if the action refused; 502 if the
     *                              module's code failed or outlived its budget; 429 if too many runs are still busy
     *                              for the person, the project or the server
     * @throws NullPointerException if an argument other than {@code input} is {@code null}
     */
    @NotNull
    public ActionViews.Answer run(@NotNull final UUID projectId,
                                  @NotNull final String module,
                                  @NotNull final String name,
                                  final int version,
                                  @Nullable final JsonNode input,
                                  @NotNull final UserEntity person) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        final Actor actor = Actor.of(Objects.requireNonNull(person, "person"));
        final EffectiveAccess access = this.permissions.of(projectId, actor);
        final ApiException unknown = ApiException.notFound("There is no action " + name + " of a module " + module
                + " in this project.");
        if (access.role().isEmpty()) {
            throw unknown;
        }
        final ModuleId moduleId;
        try {
            moduleId = ModuleId.of(module);
        } catch (final IllegalArgumentException notAnId) {
            throw unknown;
        }
        final Set<ModuleId> visible = this.calls.visibleModules(access, actor, projectId);
        if (!visible.contains(moduleId)) {
            throw unknown;
        }
        final ActionDefinition<?, ?> action = this.definitions.find(moduleId)
                .flatMap(definition -> definition.actions().stream()
                        .filter(candidate -> candidate.ref().name().equals(name)).findFirst())
                .orElseThrow(() -> unknown);
        if (action.nestedOnly()) {
            throw ApiException.notFound("The action " + name + " of the module " + module + " runs only inside the "
                    + "actions and tools of modules; nothing was changed.");
        }
        if (action.ref().version() != version) {
            throw ApiException.conflict("The action " + name + " of the module " + module + " is at version "
                    + action.ref().version() + ", and this page was built for version " + version + ". Reload the "
                    + "page; nothing was changed.");
        }
        final Unit unit = new Unit(projectId, access, actor, visible);
        final Finished finished = this.within(unit, () -> unit.top(action, input), module, name);
        if (finished.edits().isEmpty() && finished.followed().isEmpty()) {
            return new ActionViews.Answer(finished.output(), 0);
        }
        final EditApplication applied = this.router.applyUnit(actor, projectId, access, finished.edits(),
                finished.followed(), false, null, () -> false);
        if (!applied.complete()) {
            throw ApiException.conflict(Objects.requireNonNull(applied.sentence(), "sentence"));
        }
        return new ActionViews.Answer(finished.output(), applied.edits().stored());
    }

    /**
     * Opens the actions an agent's tool of a module may run in one call, for the tool dispatcher.
     *
     * <p>The tool counts as the outermost caller: it may run actions of its own module and of the modules it depends
     * on that are visible under {@code access}, at most {@link Actions#MAX_DEPTH} deep including itself, and each
     * action reads with its own module's documents. The actions' edits are kept, not applied: the dispatcher takes
     * them with {@link ToolActions#produced} after the tool returned, together with the tool's own, and applies all of
     * them as one unit.
     *
     * <p>A tool that runs actions counts as one busy run under the runner's {@link Limits limits}, against the
     * agent's person and the project, from its first action until the call is closed; the dispatcher closes it when
     * the tool's code returned, so the slot is held until that code really ended. An action beyond a limit is refused
     * with an {@link ActionFailure} before any module code runs. A tool that runs no action holds no slot.
     *
     * @param projectId the project
     * @param access    the agent's access in the project
     * @param actor     the agent acting for its person
     * @param module    the tool's module
     * @return the actions, to be closed when the tool returned
     */
    @NotNull
    public ToolActions forTool(@NotNull final UUID projectId,
                               @NotNull final EffectiveAccess access,
                               @NotNull final Actor actor,
                               @NotNull final ModuleId module) {
        final Unit unit = new Unit(Objects.requireNonNull(projectId, "projectId"),
                Objects.requireNonNull(access, "access"), Objects.requireNonNull(actor, "actor"),
                this.calls.visibleModules(access, actor, projectId));
        unit.depth = 0;
        return new ToolActions(unit, new Nested(unit, Objects.requireNonNull(module, "module")), this.slots,
                new Slots.Ticket(projectId, actor.person().id()));
    }

    /**
     * The actions one agent's tool call may run, and the edits they made, kept in their place among the tool's own.
     *
     * <p>Instances belong to one tool call and its thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ToolActions implements Actions, AutoCloseable {

        /**
         * The unit the tool's actions run in.
         */
        @NotNull
        private final Unit unit;

        /**
         * The actions of the tool's module, which keep the nested edits.
         */
        @NotNull
        private final Nested nested;

        /**
         * The runner's busy runs, which the call counts in once it runs an action.
         */
        @NotNull
        private final Slots slots;

        /**
         * The person and project the call's slot counts against.
         */
        @NotNull
        private final Slots.Ticket ticket;

        /**
         * Whether the call holds a slot, from its first action until it is closed.
         */
        private boolean holding;

        /**
         * Whether the call is closed.
         */
        private boolean closed;

        /**
         * Creates the actions.
         *
         * @param unit   the unit
         * @param nested the actions of the tool's module
         * @param slots  the runner's busy runs
         * @param ticket the person and project the call's slot counts against
         */
        private ToolActions(@NotNull final Unit unit,
                            @NotNull final Nested nested,
                            @NotNull final Slots slots,
                            @NotNull final Slots.Ticket ticket) {
            this.unit = unit;
            this.nested = nested;
            this.slots = slots;
            this.ticket = ticket;
        }

        /**
         * Lets the actions count the tool's own edits, so the edits of an action keep their place after the tool's
         * edits recorded before it ran.
         *
         * @param edits counts the edits the tool has recorded so far
         */
        public void watch(@NotNull final IntSupplier edits) {
            this.nested.watch(Objects.requireNonNull(edits, "edits"));
        }

        /**
         * Runs an action for the tool.
         *
         * @param <I>   the input record
         * @param <O>   the output record
         * @param ref   the action
         * @param input the input
         * @return the output
         * @throws ActionFailure         if the call is not allowed, the input does not fit, the action refused, or
         *                               a limit of busy runs is reached by the call's first action
         * @throws IllegalStateException if the tool has returned
         */
        @NotNull
        @Override
        public <I extends Record, O extends Record> O run(@NotNull final ActionRef<I, O> ref,
                                                          @NotNull final I input) throws ActionFailure {
            Objects.requireNonNull(ref, "ref");
            if (!this.holding && !this.closed) {
                final String full = this.slots.take(this.ticket);
                if (full != null) {
                    throw new ActionFailure("The action " + ref.name() + " of the module " + ref.module()
                            + " was not run: " + full + " Wait until they finish and try again. Nothing was "
                            + "changed.");
                }
                this.holding = true;
            }
            return this.nested.run(ref, input);
        }

        /**
         * Returns the sentence of the first fault of a module's action in this call, which the agent sees instead of
         * any result: an action that threw, returned nothing or changed more than it declares spoils the whole call,
         * even when the tool caught its exception.
         *
         * @return the sentence, or empty when no action faulted
         */
        @NotNull
        public Optional<String> fault() {
            return Optional.ofNullable(this.unit.fault);
        }

        /**
         * Returns the tool's own edits and those of the actions it ran, each with the module that produced it, in
         * the order they were made.
         *
         * @param owner the tool's module
         * @param own   the tool's own edits
         * @return the edits of the whole call
         */
        @NotNull
        public List<ToolEditRouter.Produced> produced(@NotNull final ModuleId owner, @NotNull final List<Edit> own) {
            return this.nested.interleave(Objects.requireNonNull(owner, "owner"), Objects.requireNonNull(own, "own"));
        }

        /**
         * Returns the documents the actions asked to be followed.
         *
         * @return the documents
         */
        @NotNull
        public Set<DocumentRef> followed() {
            return Set.copyOf(this.unit.followed);
        }

        /**
         * Ends the call: actions run afterwards are refused, and the call's slot, if it took one, is given back.
         * Closing again does nothing.
         */
        @Override
        public void close() {
            this.closed = true;
            this.nested.close();
            this.unit.close();
            if (this.holding) {
                this.holding = false;
                this.slots.give(this.ticket);
            }
        }
    }

    /**
     * Returns how many runs are busy, those whose code outlived its budget and still runs included.
     *
     * @return the number of busy runs
     */
    int busy() {
        return this.slots.total();
    }

    /**
     * Runs a unit's code on a thread of its own within the budget, holding a slot until the code really ends.
     *
     * @param unit   the unit
     * @param work   the code
     * @param module the action's module, for the sentences
     * @param name   the action's name, for the sentences
     * @return what the code finished with
     * @throws ApiException 429 if a limit of busy runs is reached, 502 if the code outlived the budget or the module's
     *                      code failed, and whatever the unit refused with
     */
    @NotNull
    private Finished within(@NotNull final Unit unit,
                            @NotNull final Callable<Finished> work,
                            @NotNull final String module,
                            @NotNull final String name) {
        final Slots.Ticket ticket = new Slots.Ticket(unit.projectId, unit.actor.person().id());
        final String full = this.slots.take(ticket);
        if (full != null) {
            unit.close();
            throw ApiException.tooManyRequests("The action " + name + " of the module " + module + " was not run: "
                    + full + " Wait until they finish and try again. Nothing was changed.");
        }
        final CompletableFuture<Finished> running = new CompletableFuture<>();
        final Thread thread;
        try {
            thread = this.threads.newThread(() -> {
                Finished finished = null;
                Throwable failure = null;
                try {
                    finished = work.call();
                } catch (final Throwable failed) {
                    failure = failed;
                }
                // The slot goes back before the answer, so whoever got the answer may run the next action at once.
                this.slots.give(ticket);
                if (failure == null) {
                    running.complete(finished);
                } else {
                    running.completeExceptionally(failure);
                }
            });
            thread.start();
        } catch (final RuntimeException | Error notStarted) {
            this.slots.give(ticket);
            unit.close();
            throw notStarted;
        }
        try {
            return running.get(this.budget.toMillis(), TimeUnit.MILLISECONDS);
        } catch (final TimeoutException late) {
            // Never interrupt: closing the unit ends its module calls at their next step instead.
            unit.close();
            LOG.warn("The action {} of the module {} did not finish within {} ms and was cut off; {} runs are still "
                    + "busy", name, module, this.budget.toMillis(), this.slots.total());
            throw ApiException.badGateway("The action " + name + " of the module " + module + " did not finish "
                    + "within " + seconds(this.budget) + " and was stopped. Nothing was changed.");
        } catch (final InterruptedException interrupted) {
            unit.close();
            Thread.currentThread().interrupt();
            throw ApiException.badGateway("The action " + name + " of the module " + module + " was stopped before "
                    + "it finished. Nothing was changed.");
        } catch (final ExecutionException failed) {
            if (failed.getCause() instanceof final ApiException refused) {
                throw refused;
            }
            LOG.error("Running the action {} of the module {} failed in the host", name, module, failed.getCause());
            throw ApiException.badGateway("The action " + name + " of the module " + module + " could not be run. "
                    + "Nothing was changed.");
        } finally {
            unit.close();
        }
    }

    /**
     * Writes a budget for a sentence.
     *
     * @param budget the budget
     * @return the budget in words
     */
    @NotNull
    private static String seconds(@NotNull final Duration budget) {
        final long millis = budget.toMillis();
        if (millis % 1000 == 0) {
            final long whole = millis / 1000;
            return whole == 1 ? "one second" : whole + " seconds";
        }
        return String.format(Locale.ROOT, "%.1f seconds", millis / 1000.0);
    }

    /**
     * Decodes JSON into a record through its codec.
     *
     * @param <T>   the record
     * @param type  the record's class
     * @param value the JSON; {@code null}, JSON null and a missing node count as an empty object
     * @return the record, or empty with the reason
     */
    @NotNull
    static <T extends Record> DataResult<T> decode(@NotNull final Class<T> type, @Nullable final JsonNode value) {
        final JsonNode given = value == null || value.isNull() || value.isMissingNode()
                ? JsonNodeOps.INSTANCE.emptyMap() : value;
        final Codec<T> codec = RecordCodecs.exact(type);
        return codec.parse(JsonNodeOps.INSTANCE, given);
    }

    /**
     * Encodes a record as JSON through its codec.
     *
     * @param <T>    the record
     * @param type   the record's class
     * @param record the record
     * @return the JSON, or empty with the reason
     */
    @NotNull
    static <T extends Record> DataResult<JsonNode> encode(@NotNull final Class<T> type, @NotNull final T record) {
        return RecordCodecs.exact(type).encodeStart(JsonNodeOps.INSTANCE, record);
    }

    /**
     * What a unit's code finished with.
     *
     * @param output   the top action's output as JSON
     * @param edits    every edit the unit stores, in the order the code made them, with its producing module
     * @param followed the documents whose followers the unit brings up to date
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Finished(@NotNull JsonNode output, @NotNull List<ToolEditRouter.Produced> edits,
                            @NotNull Set<DocumentRef> followed) {
    }

    /**
     * Unwinds a unit after module code failed; the unit holds the sentence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Faulted extends RuntimeException {

        /**
         * The serial version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the signal.
         *
         * @param sentence what the person sees
         */
        Faulted(@NotNull final String sentence) {
            super(sentence, null, false, false);
        }
    }

    /**
     * One run: the top action and every action it runs in turn, on one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Unit {

        /**
         * The project.
         */
        @NotNull
        private final UUID projectId;

        /**
         * The person's access.
         */
        @NotNull
        private final EffectiveAccess access;

        /**
         * The person.
         */
        @NotNull
        private final Actor actor;

        /**
         * The modules the person sees in the project.
         */
        @NotNull
        private final Set<ModuleId> visible;

        /**
         * The documents the unit's actions asked to be followed.
         */
        @NotNull
        private final Set<DocumentRef> followed = new LinkedHashSet<>();

        /**
         * How deep the action running now sits; the top action is 0.
         */
        private int depth = -1;

        /**
         * The first fault of module code, or {@code null} while there is none; once set, the unit fails whatever the
         * calling actions do.
         */
        @Nullable
        private volatile String fault;

        /**
         * Whether the unit is over, so a nested call that module code made from a kept reference is refused, and the
         * module calls of code that outlived its budget end at their next step.
         */
        private volatile boolean closed;

        /**
         * Creates the unit.
         *
         * @param projectId the project
         * @param access    the person's access
         * @param actor     the person
         * @param visible   the modules the person sees
         */
        Unit(@NotNull final UUID projectId,
             @NotNull final EffectiveAccess access,
             @NotNull final Actor actor,
             @NotNull final Set<ModuleId> visible) {
            this.projectId = projectId;
            this.access = access;
            this.actor = actor;
            this.visible = Set.copyOf(visible);
        }

        /**
         * Ends the unit, from any thread; the code still running in it is cut off at its next use of the host.
         */
        void close() {
            this.closed = true;
        }

        /**
         * Runs the top action.
         *
         * @param <I>    the input record
         * @param <O>    the output record
         * @param action the action
         * @param input  the input as the browser sent it
         * @return what it finished with
         * @throws ApiException 400 if the input does not fit, 422 if the action refused, 502 if module code failed
         */
        @NotNull
        <I extends Record, O extends Record> Finished top(@NotNull final ActionDefinition<I, O> action,
                                                          @Nullable final JsonNode input) {
            final ActionRef<I, O> ref = action.ref();
            final DataResult<I> decoded = decode(ref.input(), input);
            final Optional<I> fitting = decoded.result();
            if (fitting.isEmpty()) {
                throw ApiException.badRequest("The input does not fit the action " + ref.name() + " of the module "
                        + ref.module() + ": " + decoded.error().orElse("") + ". Nothing was changed.");
            }
            final List<ToolEditRouter.Produced> edits = new ArrayList<>();
            final O output;
            try {
                output = this.invoke(action, fitting.get(), edits, null);
            } catch (final ActionFailure refused) {
                if (this.fault != null) {
                    throw ApiException.badGateway(this.fault);
                }
                throw ApiException.invalid(action.intent() == ToolIntent.READ ? refused.getMessage()
                        : refused.getMessage() + " Nothing was changed.");
            } catch (final RuntimeException failed) {
                throw ApiException.badGateway(this.fault != null ? this.fault : this.blame(ref, failed));
            }
            if (this.fault != null) {
                throw ApiException.badGateway(this.fault);
            }
            final DataResult<JsonNode> encoded = encode(ref.output(), output);
            final Optional<JsonNode> json = encoded.result();
            if (json.isEmpty()) {
                LOG.warn("The action {} of the module {} returned an output that does not fit its schema: {}",
                        ref.name(), ref.module(), encoded.error().orElse(""));
                throw ApiException.badGateway(sentence(ref, "returned a result that does not fit its own schema"));
            }
            return new Finished(json.get(), List.copyOf(edits), Set.copyOf(this.followed));
        }

        /**
         * Runs one action of the unit and adds its edits, with those of the actions it ran, to the given list when
         * it returns normally.
         *
         * @param <I>    the input record
         * @param <O>    the output record
         * @param action the action
         * @param input  the input
         * @param sink   receives the edits when the action returns normally
         * @param caller the module whose action or tool runs the action, or {@code null} for browser code
         * @return the output
         * @throws ActionFailure if the action refused or ran too deep
         * @throws Faulted       if module code failed
         */
        @NotNull
        <I extends Record, O extends Record> O invoke(@NotNull final ActionDefinition<I, O> action,
                                                      @NotNull final I input,
                                                      @NotNull final List<ToolEditRouter.Produced> sink,
                                                      @Nullable final ModuleId caller)
                throws ActionFailure {
            final ActionRef<I, O> ref = action.ref();
            if (this.depth + 1 > Actions.MAX_DEPTH) {
                throw new ActionFailure("The action " + ref.name() + " of the module " + ref.module() + " was not "
                        + "run, because actions may run other actions at most " + Actions.MAX_DEPTH + " deep.");
            }
            this.depth++;
            final Nested nested = new Nested(this, ref.module());
            try (ModuleCall call = ActionRunner.this.calls.open(this.access, this.actor, this.projectId,
                    ref.module())) {
                call.endWhen(() -> this.closed);
                final HostActionCall<I> host = new HostActionCall<>(input, call, nested, caller);
                nested.watch(() -> host.edits().edits().size());
                final O output;
                try {
                    output = action.provider().run(host);
                } catch (final ActionFailure | Faulted passOn) {
                    throw passOn;
                } catch (final RuntimeException failed) {
                    throw this.faulted(ref, "failed while it ran", failed);
                }
                if (output == null) {
                    throw this.faulted(ref, "returned nothing", null);
                }
                final List<Edit> own = host.edits().edits();
                final ToolIntent intent = action.intent();
                for (final Edit edit : own) {
                    if (!intent.includes(edit.intent())) {
                        throw this.faulted(ref, intent == ToolIntent.READ ? "is a reading action and returned "
                                + "changes" : "returned a change beyond what it declares it does ("
                                + edit.intent().name().toLowerCase(Locale.ROOT) + ")", null);
                    }
                }
                sink.addAll(nested.interleave(ref.module(), own));
                this.followed.addAll(host.edits().followed());
                return output;
            } finally {
                nested.close();
                this.depth--;
            }
        }

        /**
         * Records a fault of module code, logs it against the module and returns the signal that unwinds the unit.
         *
         * @param ref    the action whose code failed
         * @param what   what it did wrong, in words
         * @param thrown what it threw, or {@code null}
         * @return the signal
         */
        @NotNull
        private Faulted faulted(@NotNull final ActionRef<?, ?> ref,
                                @NotNull final String what,
                                @Nullable final Throwable thrown) {
            final String sentence = sentence(ref, what);
            if (this.fault == null) {
                this.fault = sentence;
                LOG.warn("The action {} of the module {} {}", ref.name(), ref.module(), what, thrown);
            }
            return new Faulted(Objects.requireNonNull(this.fault));
        }

        /**
         * Blames a failure that escaped without being recorded, which only host code can cause.
         *
         * @param ref    the top action
         * @param failed the failure
         * @return the sentence
         */
        @NotNull
        private String blame(@NotNull final ActionRef<?, ?> ref, @NotNull final RuntimeException failed) {
            LOG.error("The action {} of the module {} failed outside its code", ref.name(), ref.module(), failed);
            return sentence(ref, "could not be run");
        }

        /**
         * Runs a nested action for the action that runs now.
         *
         * @param <I>    the input record
         * @param <O>    the output record
         * @param caller the module of the calling action
         * @param ref    the nested action
         * @param input  the input
         * @param sink   receives the nested action's edits when it returns normally
         * @return the output
         * @throws ActionFailure if the call is not allowed, the input does not fit, or the action refused
         */
        @NotNull
        <I extends Record, O extends Record> O nested(@NotNull final ModuleId caller,
                                                      @NotNull final ActionRef<I, O> ref,
                                                      @NotNull final I input,
                                                      @NotNull final List<ToolEditRouter.Produced> sink)
                throws ActionFailure {
            if (this.closed) {
                throw new IllegalStateException("The action call is over; actions run only while it lasts");
            }
            final ModuleId target = ref.module();
            final Optional<ModuleDefinition> callerDefinition = ActionRunner.this.definitions.find(caller);
            final boolean dependency = callerDefinition.isPresent() && callerDefinition.get().dependencies().stream()
                    .map(ModuleDependency::module).anyMatch(target::equals);
            if (!target.equals(caller) && !dependency) {
                throw new ActionFailure("The module " + caller + " may run actions of its own and of the modules "
                        + "it depends on, and " + target + " is neither.");
            }
            if (!this.visible.contains(target)) {
                throw new ActionFailure("The module " + target + " is not switched on in this project or not "
                        + "visible to you, so its action " + ref.name() + " cannot run.");
            }
            final Optional<ActionDefinition<I, O>> found = ActionRunner.this.definitions.find(target)
                    .flatMap(definition -> definition.action(ref));
            if (found.isEmpty() || found.get().ref().input() != ref.input()
                    || found.get().ref().output() != ref.output()) {
                throw new ActionFailure("The module " + target + " has no action " + ref.name() + " at version "
                        + ref.version() + ".");
            }
            final DataResult<JsonNode> encoded = encode(ref.input(), Objects.requireNonNull(input, "input"));
            final Optional<I> fitting = encoded.result().flatMap(json -> decode(ref.input(), json).result());
            if (fitting.isEmpty()) {
                throw new ActionFailure("The input does not fit the action " + ref.name() + " of the module "
                        + target + ".");
            }
            return this.invoke(found.get(), fitting.get(), sink, caller);
        }
    }

    /**
     * The actions one running action may run, and the edits they made, by where in its own edits they were made.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Nested implements Actions {

        /**
         * The unit.
         */
        @NotNull
        private final Unit unit;

        /**
         * The module of the action these are for.
         */
        @NotNull
        private final ModuleId module;

        /**
         * The nested edits, each with how many own edits the action had recorded when the nested action returned.
         */
        @NotNull
        private final List<Placed> placed = new ArrayList<>();

        /**
         * Counts the edits the calling action has recorded so far, so nested edits keep their place among them.
         */
        @Nullable
        private IntSupplier recorded;

        /**
         * Whether the calling action has returned.
         */
        private boolean closed;

        /**
         * Creates the actions.
         *
         * @param unit   the unit
         * @param module the module of the calling action
         */
        Nested(@NotNull final Unit unit, @NotNull final ModuleId module) {
            this.unit = unit;
            this.module = module;
        }

        /**
         * Lets the actions see the calling action's edits, so nested edits keep their place among them.
         *
         * @param edits counts the calling action's recorded edits
         */
        void watch(@NotNull final IntSupplier edits) {
            this.recorded = edits;
        }

        /**
         * Ends the calling action.
         */
        void close() {
            this.closed = true;
        }

        /**
         * Runs a nested action and keeps its edits in their place among the calling action's own.
         *
         * @param <I>   the input record
         * @param <O>   the output record
         * @param ref   the action
         * @param input the input
         * @return the output
         * @throws ActionFailure         if the call is not allowed, the input does not fit, or the action refused
         * @throws IllegalStateException if the calling action has returned
         */
        @NotNull
        @Override
        public <I extends Record, O extends Record> O run(@NotNull final ActionRef<I, O> ref,
                                                          @NotNull final I input) throws ActionFailure {
            Objects.requireNonNull(ref, "ref");
            Objects.requireNonNull(input, "input");
            if (this.closed) {
                throw new IllegalStateException("The calling action has returned; it can run no more actions");
            }
            final List<ToolEditRouter.Produced> edits = new ArrayList<>();
            final O output = this.unit.nested(this.module, ref, input, edits);
            final int after = this.recorded == null ? Integer.MAX_VALUE : this.recorded.getAsInt();
            this.placed.add(new Placed(after, edits));
            return output;
        }

        /**
         * Puts the calling action's own edits and the nested edits in the order they were made.
         *
         * @param owner the calling action's module
         * @param own   the calling action's own edits
         * @return every edit with its producing module, in order
         */
        @NotNull
        List<ToolEditRouter.Produced> interleave(@NotNull final ModuleId owner, @NotNull final List<Edit> own) {
            final List<ToolEditRouter.Produced> all = new ArrayList<>(own.size());
            int next = 0;
            for (final Placed nested : this.placed) {
                final int until = Math.min(nested.after(), own.size());
                while (next < until) {
                    all.add(new ToolEditRouter.Produced(owner.value(), own.get(next++)));
                }
                all.addAll(nested.edits());
            }
            while (next < own.size()) {
                all.add(new ToolEditRouter.Produced(owner.value(), own.get(next++)));
            }
            return all;
        }

        /**
         * The edits of one nested action that returned normally.
         *
         * @param after how many own edits the calling action had recorded by then
         * @param edits the nested edits
         * @author Erik Pförtner
         * @since 0.1.0
         */
        private record Placed(int after, @NotNull List<ToolEditRouter.Produced> edits) {
        }
    }

    /**
     * Writes the sentence the person sees for a fault of module code.
     *
     * @param ref  the action
     * @param what what it did wrong
     * @return the sentence
     */
    @NotNull
    private static String sentence(@NotNull final ActionRef<?, ?> ref, @NotNull final String what) {
        return "The action " + ref.name() + " of the module " + ref.module() + " " + what + ". This is a fault of the "
                + "module, not of your request; nothing was changed.";
    }

    /**
     * How many runs of module code may be busy at once. A run is busy from the moment its code starts until the code
     * really ends, even when it outlived its budget and its person was answered long ago.
     *
     * @param perPerson  how many runs one person may have busy in one project, positive
     * @param perProject how many runs may be busy in one project, positive
     * @param total      how many runs may be busy on the whole server, positive
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Limits(int perPerson, int perProject, int total) {

        /**
         * The limits the server runs with unless it is told otherwise: sixteen runs per person in a project, so a page
         * that asks several things at once is not refused, thirty-two per project and sixty-four on the server. Code
         * that never ends in time holds a processor while it runs, so a server with few processors sets a lower total.
         */
        @NotNull
        public static final Limits DEFAULT = new Limits(16, 32, 64);

        /**
         * Checks the limits.
         *
         * @param perPerson  how many runs one person may have busy in one project, positive
         * @param perProject how many runs may be busy in one project, positive
         * @param total      how many runs may be busy on the whole server, positive
         * @throws IllegalArgumentException if a limit is not positive
         */
        public Limits {
            if (perPerson < 1 || perProject < 1 || total < 1) {
                throw new IllegalArgumentException("Every limit of busy actions must be positive, not " + perPerson
                        + ", " + perProject + " and " + total);
            }
        }
    }

    /**
     * Counts busy runs by person and project, by project and in all, and hands out a slot only when no limit is
     * reached. Every count changes under the slots' own lock, so taking a slot checks and counts all three at once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Slots {

        /**
         * The limits.
         */
        @NotNull
        private final Limits limits;

        /**
         * The busy runs per person in a project; a ticket without busy runs has no entry.
         */
        @NotNull
        private final Map<Ticket, Integer> perPerson = new HashMap<>();

        /**
         * The busy runs per project; a project without busy runs has no entry.
         */
        @NotNull
        private final Map<UUID, Integer> perProject = new HashMap<>();

        /**
         * The busy runs on the server.
         */
        private int total;

        /**
         * Creates the slots.
         *
         * @param limits the limits
         */
        Slots(@NotNull final Limits limits) {
            this.limits = limits;
        }

        /**
         * Takes a slot for a run, unless a limit is reached.
         *
         * @param ticket the person and project of the run
         * @return {@code null} when the slot was taken, otherwise the sentence that says which limit is reached
         */
        @Nullable
        synchronized String take(@NotNull final Ticket ticket) {
            if (this.perPerson.getOrDefault(ticket, 0) >= this.limits.perPerson()) {
                return "you already have " + this.limits.perPerson() + " actions still running in this project.";
            }
            if (this.perProject.getOrDefault(ticket.projectId(), 0) >= this.limits.perProject()) {
                return this.limits.perProject() + " actions are still running in this project.";
            }
            if (this.total >= this.limits.total()) {
                return this.limits.total() + " actions are still running on this server.";
            }
            this.perPerson.merge(ticket, 1, Integer::sum);
            this.perProject.merge(ticket.projectId(), 1, Integer::sum);
            this.total++;
            return null;
        }

        /**
         * Gives a run's slot back once its code really ended.
         *
         * @param ticket the person and project of the run
         */
        synchronized void give(@NotNull final Ticket ticket) {
            this.perPerson.computeIfPresent(ticket, (key, count) -> count > 1 ? count - 1 : null);
            this.perProject.computeIfPresent(ticket.projectId(), (key, count) -> count > 1 ? count - 1 : null);
            this.total--;
        }

        /**
         * Returns how many runs are busy on the server.
         *
         * @return the number of busy runs
         */
        synchronized int total() {
            return this.total;
        }

        /**
         * The person and project a run's slot counts against.
         *
         * @param projectId the project
         * @param personId  the person
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Ticket(@NotNull UUID projectId, @NotNull UUID personId) {
        }
    }
}
