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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.platform.modules.agent.AgentContentFixtures;
import de.splatgames.parison.server.platform.modules.agent.CappedDocuments;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import de.splatgames.parison.server.testing.AgentAccess;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.testing.CountingTransactions;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

/**
 * The action runner over fakes: the three workbench modules, a person's access, a router whose patches and document
 * service are mocks, and transactions that count.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ActionRig {

    /**
     * The project.
     */
    @NotNull
    static final UUID PROJECT = UUID.fromString("019a0000-0000-7000-8000-0000000000a1");

    /**
     * The person.
     */
    @NotNull
    final UserEntity person = AgentFixtures.person("aiko");

    /**
     * The person's access; tests narrow it.
     */
    @NotNull
    final AgentAccess access = new AgentAccess()
            .module(Workbench.Bench.ID.value(), ModuleAccess.CHANGE)
            .module(Workbench.Shelf.ID.value(), ModuleAccess.CHANGE)
            .module(Workbench.Attic.ID.value(), ModuleAccess.CHANGE)
            .allow(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE);

    /**
     * The modules enabled in the project; tests remove some.
     */
    @NotNull
    final Set<ModuleId> enabled = new LinkedHashSet<>(List.of(Workbench.Bench.ID, Workbench.Shelf.ID,
            Workbench.Attic.ID));

    /**
     * The patches, a mock that applies everything.
     */
    @NotNull
    final DocumentPatches patches = mock(DocumentPatches.class);

    /**
     * The document service, a mock.
     */
    @NotNull
    final DocumentService documents = mock(DocumentService.class, RETURNS_DEEP_STUBS);

    /**
     * The transactions.
     */
    @NotNull
    final CountingTransactions transactions = new CountingTransactions();

    /**
     * What the person may do with each document, by id, as module calls answer it; a missing id is unreadable.
     */
    @NotNull
    final Map<String, DocumentRights> rights = new HashMap<>(Map.of(
            Workbench.BENCH_DOC.toString(), DocumentRights.change(Workbench.Bench.ID),
            Workbench.SHELF_DOC.toString(), DocumentRights.change(Workbench.Shelf.ID),
            Workbench.ATTIC_DOC.toString(), DocumentRights.read(Workbench.Attic.ID)));

    /**
     * The active definitions.
     */
    @NotNull
    final AgentContentFixtures.Fixed definitions = new AgentContentFixtures.Fixed(List.of(
            ModuleDefinition.of(new Workbench.Bench()), ModuleDefinition.of(new Workbench.Shelf()),
            ModuleDefinition.of(new Workbench.Attic())));

    /**
     * Creates the rig.
     */
    ActionRig() {
        when(this.patches.apply(any(), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
    }

    /**
     * Returns the person as the actor.
     *
     * @return the actor
     */
    @NotNull
    Actor actor() {
        return Actor.of(this.person);
    }

    /**
     * Builds a runner with the given budget.
     *
     * @param budget the budget of one call
     * @return the runner
     */
    @NotNull
    ActionRunner runner(@NotNull final Duration budget) {
        return this.runner(budget, ActionRunner.Limits.DEFAULT);
    }

    /**
     * Builds a runner with the given budget and limits.
     *
     * @param budget the budget of one call
     * @param limits how many runs may be busy at once
     * @return the runner
     */
    @NotNull
    ActionRunner runner(@NotNull final Duration budget, @NotNull final ActionRunner.Limits limits) {
        final Permissions permissions = mock(Permissions.class);
        when(permissions.of(eq(PROJECT), any())).thenReturn(this.access);
        return new ActionRunner(this.definitions, new Calls(), permissions, this.router(), budget, limits);
    }

    /**
     * Builds a runner with the default budget.
     *
     * @return the runner
     */
    @NotNull
    ActionRunner runner() {
        return this.runner(ActionRunner.DEFAULT_BUDGET);
    }

    /**
     * Builds the router over the mocks.
     *
     * @return the router
     */
    @NotNull
    ToolEditRouter router() {
        return new ToolEditRouter(this.queries(), nothing(), provided(DocumentPatches.class, this.patches), nothing(),
                nothing(), this.documents, this.budgets(), nothing(), this.transactions);
    }

    /**
     * Builds the agent budgets, which allow an agent one write an hour; a person's edits never take from them.
     *
     * @return the budgets
     */
    @NotNull
    CallBudgets budgets() {
        final Clock clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC);
        return new CallBudgets(clock, () -> new AgentSettings(true, true, true, List.of(), 100, 1, 100_000,
                Duration.ofDays(1), Duration.ofDays(1)));
    }

    /**
     * Builds the queries, which place the three workbench documents.
     *
     * @return the queries
     */
    @NotNull
    ToolQueries queries() {
        final ToolQueries queries = mock(ToolQueries.class);
        when(queries.places(eq(PROJECT), any())).thenReturn(Map.of(
                Workbench.BENCH_DOC, new DocumentPlace(PROJECT, Workbench.BENCH_DOC, Workbench.Bench.ID.value(),
                        "benches", null),
                Workbench.SHELF_DOC, new DocumentPlace(PROJECT, Workbench.SHELF_DOC, Workbench.Shelf.ID.value(),
                        "shelves", null),
                Workbench.ATTIC_DOC, new DocumentPlace(PROJECT, Workbench.ATTIC_DOC, Workbench.Attic.ID.value(),
                        "boxes", null)));
        return queries;
    }

    /**
     * Returns a provider of one bean.
     *
     * @param <T>  the bean's type
     * @param type the bean's type
     * @param bean the bean
     * @return the provider
     */
    @NotNull
    static <T> ObjectProvider<T> provided(@NotNull final Class<T> type, @NotNull final T bean) {
        final StaticListableBeanFactory factory = new StaticListableBeanFactory();
        factory.addBean(type.getSimpleName(), bean);
        return factory.getBeanProvider(type);
    }

    /**
     * Returns a provider that never has a bean.
     *
     * @param <T> the bean's type
     * @return the provider
     */
    @NotNull
    @SuppressWarnings("unchecked")
    static <T> ObjectProvider<T> nothing() {
        return (ObjectProvider<T>) new StaticListableBeanFactory().getBeanProvider(Void.class);
    }

    /**
     * Module calls over the enabled workbench modules, with no stored documents.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Calls implements ModuleCalls {

        /**
         * Creates the calls.
         */
        Calls() {
        }

        /**
         * Returns the enabled workbench modules in the rig's project.
         *
         * @param access    the access
         * @param actor     the actor
         * @param projectId the project
         * @return the modules
         */
        @NotNull
        @Override
        public Set<ModuleId> visibleModules(@NotNull final EffectiveAccess access,
                                            @NotNull final Actor actor,
                                            @NotNull final UUID projectId) {
            return projectId.equals(PROJECT) ? Set.copyOf(ActionRig.this.enabled) : Set.of();
        }

        /**
         * Opens a call over the module's fixture documents.
         *
         * @param access    the access
         * @param actor     the actor
         * @param projectId the project
         * @param module    the module
         * @return the call
         * @throws IllegalArgumentException if the module is not enabled
         */
        @NotNull
        @Override
        public ModuleCall open(@NotNull final EffectiveAccess access,
                               @NotNull final Actor actor,
                               @NotNull final UUID projectId,
                               @NotNull final ModuleId module) {
            if (!this.visibleModules(access, actor, projectId).contains(module)) {
                throw new IllegalArgumentException("The module " + module + " is not available");
            }
            final ModuleCall.Lifetime lifetime = new ModuleCall.Lifetime();
            final CappedDocuments documents = new CappedDocuments(projectId, Set.of(module), access,
                    ActionRig.this.definitions, new AgentContentFixtures.Memory(), lifetime::isOpen);
            return new ModuleCall(projectId, module, new ToolCaller(actor.person().displayName(),
                    actor.agent() == null ? null : actor.agent().name()), documents.only(module), Services.none(),
                    lifetime, document -> Optional.ofNullable(ActionRig.this.rights.get(document.id())));
        }
    }
}
