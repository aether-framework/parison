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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.audit.AgentCalls;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.platform.modules.action.ActionRunner;
import de.splatgames.parison.server.platform.modules.agent.AgentContentFixtures;
import de.splatgames.parison.server.platform.modules.agent.CappedDocuments;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTools;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.StringNode;

/**
 * Tests module tools that run module actions: the tool's call is an action call, the edits of the tool and its
 * actions are applied as one unit in the order they were made, and a reading tool, a broken action or a refused edit
 * writes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("An agent's tool runs module actions as one unit")
final class ToolActionDispatchTest {

    /**
     * Reads the arguments.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The project.
     */
    @NotNull
    private static final UUID PROJECT = UUID.fromString("019a0000-0000-7000-8000-0000000000a1");

    /**
     * The drawer the tools change.
     */
    @NotNull
    private static final UUID DRAWER = UUID.fromString("019a0000-0000-7000-8000-0000000000d1");

    /**
     * A document of another module, which the chest's action may not change.
     */
    @NotNull
    private static final UUID FOREIGN = UUID.fromString("019a0000-0000-7000-8000-0000000000d2");

    /**
     * The agent.
     */
    @NotNull
    private static final AgentRef AGENT = AgentFixtures.agent("Claude");

    /**
     * The agent acting for its person.
     */
    @NotNull
    private static final Actor ACTOR = AgentFixtures.actor(AgentFixtures.person("aiko"), AGENT);

    /**
     * The module.
     */
    @NotNull
    private static final ModuleDefinition CHEST = ModuleDefinition.of(new Chest());

    /**
     * Applies the edits.
     */
    private DocumentPatches patches;

    /**
     * The agent's access.
     */
    private AgentAccess access;

    /**
     * Prepares the patches and the access.
     */
    @BeforeEach
    void setUp() {
        this.patches = mock(DocumentPatches.class);
        when(this.patches.apply(any(), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        this.access = new AgentAccess().module(Chest.ID.value(), ModuleAccess.CHANGE).allow(Action.ADD,
                Action.CHANGE);
    }

    /**
     * The tool's call can run actions, and their edits sit in place among the tool's own, stored in one unit.
     */
    @Test
    @DisplayName("the tool's edits and its action's edits are stored together in the order they were made")
    void storesTheWholeCall() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_chest__drawers_tidy", this.args(),
                () -> false);

        assertThat(outcome.error()).as(outcome.text()).isFalse();
        assertThat(outcome.edits()).isEqualTo(new EditCount(3, 0, 0));
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<PathEdit>> edits = ArgumentCaptor.forClass(List.class);
        final ArgumentCaptor<Actor> actor = ArgumentCaptor.forClass(Actor.class);
        verify(this.patches).apply(actor.capture(), edits.capture());
        assertThat(actor.getValue().person()).isSameAs(ACTOR.person());
        assertThat(actor.getValue().agent()).isNotNull();
        assertThat(actor.getValue().agent().connectionId()).isEqualTo(ACTOR.agent().connectionId());
        assertThat(actor.getValue().agent().callId()).as("the unit is stamped with its call").isNotNull();
        assertThat(edits.getValue()).extracting(edit -> edit.value().asString()).containsExactly("before",
                "by the action", "after");
    }

    /**
     * A reading tool may not write through an action either.
     */
    @Test
    @DisplayName("a reading tool whose action changes something is a fault, and nothing is written")
    void readingToolsStayReading() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_chest__drawers_peek", this.args(),
                () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).contains("is a reading tool and returned changes");
        verifyNoInteractions(this.patches);
    }

    /**
     * An action that breaks spoils the call even when the tool caught it.
     */
    @Test
    @DisplayName("an action that breaks is reported, even when the tool caught it, and nothing is written")
    void brokenActionsSpoilTheCall() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_chest__drawers_swallow", this.args(),
                () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).contains("break").contains("acme.chest").contains("nothing was changed")
                .doesNotContain("on purpose");
        verifyNoInteractions(this.patches);
    }

    /**
     * An action's edits are checked like the tool's own: one refused edit refuses the whole unit, including the
     * tool's edit made before.
     */
    @Test
    @DisplayName("an action's edit outside what may be changed refuses the whole call, the tool's edits too")
    void refusedActionEditsRefuseTheUnit() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_chest__drawers_reach", this.args(),
                () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).doesNotContain("There is no tool");
        assertThat(outcome.edits()).as("both edits of the unit are refused, none stored")
                .isEqualTo(new EditCount(0, 0, 2));
        verifyNoInteractions(this.patches);
    }

    /**
     * Without an action runner, a tool's actions are refused with a sentence, not a crash.
     */
    @Test
    @DisplayName("on a server without actions, a tool's action is refused and the tool can say so")
    void withoutRunner() {
        final ToolOutcome outcome = this.dispatcher(false).call(ACTOR, "acme_chest__drawers_tidy", this.args(),
                () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).contains("Actions cannot run on this server");
        verifyNoInteractions(this.patches);
    }

    /**
     * Builds the dispatcher with an action runner.
     *
     * @return the dispatcher
     */
    @NotNull
    private HostToolDispatcher dispatcher() {
        return this.dispatcher(true);
    }

    /**
     * Builds the dispatcher.
     *
     * @param actions whether an action runner is installed
     * @return the dispatcher
     */
    @NotNull
    private HostToolDispatcher dispatcher(final boolean actions) {
        final Clock clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC);
        final CallBudgets budgets = new CallBudgets(clock, () -> new AgentSettings(true, true, true, List.of(),
                100, 100, 100_000, Duration.ofDays(1), Duration.ofDays(1)));
        final ToolQueries queries = mock(ToolQueries.class);
        when(queries.projectNames(any())).thenReturn(Map.of(PROJECT, "Sonnenbach"));
        when(queries.places(eq(PROJECT), any())).thenReturn(Map.of(DRAWER, new DocumentPlace(PROJECT, DRAWER,
                Chest.ID.value(), "drawers", null), FOREIGN, new DocumentPlace(PROJECT, FOREIGN, "acme.other",
                "things", null)));
        final ToolEditRouter router = new ToolEditRouter(queries, nothing(), provided(DocumentPatches.class,
                this.patches), nothing(), nothing(), mock(DocumentService.class), budgets,
                nothing(), new CountingTransactions());
        final Permissions permissions = mock(Permissions.class);
        when(permissions.of(eq(PROJECT), any())).thenReturn(this.access);
        final AgentConnections connections = mock(AgentConnections.class);
        when(connections.find(AGENT.connectionId())).thenReturn(Optional.of(AgentFixtures.connection(
                AgentFixtures.person("aiko"), AGENT, AgentMode.ACCEPT_ALL, AgentFixtures.grant(PROJECT,
                        Chest.ID.value(), Action.READ, Action.ADD, Action.CHANGE))));
        final ModuleCalls calls = new ChestCalls();
        final HostToolRegistry registry = new HostToolRegistry(new ModuleTools(List.of(CHEST)),
                new StaticListableBeanFactory().getBeanProvider(CoreTool.class),
                provided(Permissions.class, permissions), provided(AgentConnections.class, connections), calls,
                queries, ToolOffers.FROM_THE_START, nothing());
        final ObjectProvider<ActionRunner> runner = actions ? provided(ActionRunner.class, new ActionRunner(
                new AgentContentFixtures.Fixed(List.of(CHEST)), calls, permissions, router,
                ActionRunner.DEFAULT_BUDGET)) : nothing();
        return new HostToolDispatcher(registry, calls, router, budgets, provided(AgentCalls.class,
                mock(AgentCalls.class)), runner, clock, JSON);
    }

    /**
     * Returns the arguments of a call on the drawer.
     *
     * @return the arguments
     */
    @NotNull
    private JsonNode args() {
        return JSON.readTree("{\"project\":\"" + PROJECT + "\",\"drawer\":\"" + DRAWER + "\"}");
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
    private static <T> ObjectProvider<T> provided(@NotNull final Class<T> type, @NotNull final T bean) {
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
    private static <T> ObjectProvider<T> nothing() {
        return (ObjectProvider<T>) new StaticListableBeanFactory().getBeanProvider(Void.class);
    }

    /**
     * Records a title edit on the named drawer.
     *
     * @param call  the call
     * @param title the title
     */
    private static void title(@NotNull final ToolCall<Open> call, @NotNull final String title) {
        call.edits().set(DocumentRef.of(call.input().drawer()), DocumentPath.parse("/title"), null,
                StringNode.valueOf(title));
    }

    /**
     * Runs the chest's label action from a tool.
     *
     * @param call   the tool's call
     * @param action the action
     * @param input  the action's input
     * @throws ToolFailure if the call cannot run actions or the action refused
     */
    private static void label(@NotNull final ToolCall<Open> call, @NotNull final ActionRef<Open, Done> action,
                              @NotNull final Open input) throws ToolFailure {
        if (!(call instanceof final ActionCall<?> actions)) {
            throw new ToolFailure("This call cannot run actions");
        }
        try {
            actions.actions().run(action, input);
        } catch (final ActionFailure refused) {
            throw new ToolFailure(refused.getMessage());
        }
    }

    /**
     * A module whose tools run its actions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Chest implements ParisonModule {

        /**
         * The module's id.
         */
        @NotNull
        static final ModuleId ID = ModuleId.of("acme.chest");

        /**
         * The drawers.
         */
        @NotNull
        static final DocumentType<Drawer> DRAWERS = DocumentType.of(ID, "drawers", Drawer.class);

        /**
         * Labels a drawer.
         */
        @NotNull
        static final ActionRef<Open, Done> LABEL = ActionRef.of(ID, "label", 1, Open.class, Done.class);

        /**
         * Breaks.
         */
        @NotNull
        static final ActionRef<Open, Done> BREAK = ActionRef.of(ID, "break", 1, Open.class, Done.class);

        /**
         * Tidies a drawer: a title before, the label action, a title after.
         */
        @NotNull
        static final ToolRef<Open, Done> TIDY = ToolRef.of(ID, "drawers_tidy", 1, Open.class, Done.class);

        /**
         * Reads a drawer, and labels it on the side.
         */
        @NotNull
        static final ToolRef<Open, Done> PEEK = ToolRef.of(ID, "drawers_peek", 1, Open.class, Done.class);

        /**
         * Runs the breaking action and swallows the failure.
         */
        @NotNull
        static final ToolRef<Open, Done> SWALLOW = ToolRef.of(ID, "drawers_swallow", 1, Open.class, Done.class);

        /**
         * Titles the drawer, then labels a document of another module.
         */
        @NotNull
        static final ToolRef<Open, Done> REACH = ToolRef.of(ID, "drawers_reach", 1, Open.class, Done.class);

        /**
         * Creates the module.
         */
        public Chest() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Chest");
            module.document(DRAWERS).data(new DataVersion(1), new DeskModule.Data()).initial(() -> new Drawer(""));
            module.action(LABEL, call -> {
                call.edits().set(DocumentRef.of(call.input().drawer()), DocumentPath.parse("/title"), null,
                        StringNode.valueOf("by the action"));
                return new Done("labeled");
            }).title("Label").intent(ToolIntent.CHANGE);
            module.action(BREAK, call -> {
                throw new IllegalStateException("The chest breaks on purpose");
            }).title("Break").intent(ToolIntent.READ);
            module.tool(TIDY, call -> {
                title(call, "before");
                label(call, LABEL, call.input());
                title(call, "after");
                return ToolResult.of(new Done("tidy"), call.edits());
            }).title("Tidy a drawer").description("Titles a drawer around its label.").intent(ToolIntent.CHANGE);
            module.tool(REACH, call -> {
                title(call, "before");
                label(call, LABEL, new Open(FOREIGN.toString()));
                return ToolResult.of(new Done("reached"), call.edits());
            }).title("Reach").description("Labels another module's document.").intent(ToolIntent.CHANGE);
            module.tool(PEEK, call -> {
                label(call, LABEL, call.input());
                return ToolResult.of(new Done("peeked"));
            }).title("Peek").description("Reads a drawer.").intent(ToolIntent.READ);
            module.tool(SWALLOW, call -> {
                try {
                    label(call, BREAK, call.input());
                } catch (final ToolFailure | RuntimeException swallowed) {
                    // The tool pretends nothing happened; the host must not.
                }
                return ToolResult.of(new Done("fine"));
            }).title("Swallow").description("Hides a failure.").intent(ToolIntent.READ);
        }
    }

    /**
     * A drawer.
     *
     * @param title the title
     */
    public record Drawer(@ToolField("The title") @NotNull String title) {
    }

    /**
     * Names a drawer.
     *
     * @param drawer the drawer's id
     */
    public record Open(@ToolField("Id of the drawer") @NotNull String drawer) {
    }

    /**
     * What a tool or action says.
     *
     * @param text the text
     */
    public record Done(@ToolField("The text") @NotNull String text) {
    }

    /**
     * Module calls that offer the chest in the project.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ChestCalls implements ModuleCalls {

        /**
         * Creates the calls.
         */
        ChestCalls() {
        }

        /**
         * Returns the chest in the project.
         *
         * @param access    the access
         * @param actor     the actor
         * @param projectId the project
         * @return the visible modules
         */
        @NotNull
        @Override
        public Set<ModuleId> visibleModules(@NotNull final EffectiveAccess access,
                                            @NotNull final Actor actor,
                                            @NotNull final UUID projectId) {
            return projectId.equals(PROJECT) ? Set.of(Chest.ID) : Set.of();
        }

        /**
         * Opens a call of the chest with no stored documents.
         *
         * @param access    the access
         * @param actor     the actor
         * @param projectId the project
         * @param module    the module
         * @return the call
         */
        @NotNull
        @Override
        public ModuleCall open(@NotNull final EffectiveAccess access,
                               @NotNull final Actor actor,
                               @NotNull final UUID projectId,
                               @NotNull final ModuleId module) {
            final ModuleCall.Lifetime lifetime = new ModuleCall.Lifetime();
            final CappedDocuments documents = new CappedDocuments(projectId, Set.of(module), access,
                    new AgentContentFixtures.Fixed(List.of(CHEST)), new AgentContentFixtures.Memory(),
                    lifetime::isOpen);
            return new ModuleCall(projectId, module, new ToolCaller(actor.person().displayName(),
                    actor.agent() == null ? null : actor.agent().name()), documents.only(module),
                    Services.none(), lifetime);
        }
    }
}
