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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.guard.DocumentChange;
import de.splatgames.parison.server.content.document.guard.WriteRefused;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.LeafKind;
import de.splatgames.parison.server.content.document.patch.LeafOutcome;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.audit.AgentCall;
import de.splatgames.parison.server.platform.mcp.audit.AgentCalls;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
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

/**
 * The failure paths of one tool call, end to end through the registry, the dispatcher and the edit router: a tool
 * that throws, refuses, returns nothing, returns changes it may not make; a call outside the grant, in another
 * project, with malformed arguments, over the budget or cancelled. Each must answer with a plain sentence, write
 * nothing, and be logged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ToolDispatchFailureTest {

    /**
     * Reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The granted project.
     */
    @NotNull
    private static final UUID PROJECT = UUID.fromString("019a0000-0000-7000-8000-0000000000a1");

    /**
     * A project the grant does not name.
     */
    @NotNull
    private static final UUID ELSEWHERE = UUID.fromString("019a0000-0000-7000-8000-0000000000a2");

    /**
     * A card.
     */
    @NotNull
    private static final UUID CARD = UUID.fromString("019a0000-0000-7000-8000-0000000000c1");

    /**
     * The agent's reference.
     */
    @NotNull
    private static final AgentRef AGENT = AgentFixtures.agent("Claude");

    /**
     * The agent.
     */
    @NotNull
    private static final Actor ACTOR = AgentFixtures.actor(AgentFixtures.person("aiko"), AGENT);

    /**
     * The patches.
     */
    private DocumentPatches patches;

    /**
     * The call log.
     */
    private AgentCalls log;

    /**
     * The agent's access to the granted project.
     */
    private AgentAccess access;

    /**
     * The connection's grant now.
     */
    private ConnectionGrant grant;

    /**
     * Whether the connection is revoked.
     */
    private boolean revoked;

    /**
     * The calls per minute.
     */
    private int callsPerMinute;

    /**
     * The most characters of one answer.
     */
    private int resultCharacters;

    /**
     * Sets up a connection that may read, add and change cards in one project.
     */
    @BeforeEach
    void setUp() {
        this.patches = mock(DocumentPatches.class);
        when(this.patches.apply(any(), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        this.log = mock(AgentCalls.class);
        this.grant = AgentFixtures.grant(PROJECT, DeskModule.ID.value(), Action.READ, Action.ADD, Action.CHANGE);
        this.access = new AgentAccess().module(DeskModule.ID.value(), ModuleAccess.CHANGE).allow(Action.ADD,
                Action.CHANGE);
        this.revoked = false;
        this.callsPerMinute = 100;
        this.resultCharacters = 100_000;
    }

    @Test
    @DisplayName("the list holds the granted tools under their published names, each with the project argument")
    void lists() {
        final List<RegisteredTool> tools = this.registry(true).visible(ACTOR);

        assertThat(tools).extracting(RegisteredTool::name).containsExactly("acme_desk__boom_read",
                "acme_desk__cards_change", "acme_desk__cards_read", "acme_desk__empty_read",
                "acme_desk__overreach_add", "acme_desk__refuse_read", "acme_desk__sneaky_read");
        final JsonNode schema = tools.get(2).inputSchema();
        assertThat(schema.path("required").toString()).isEqualTo("[\"project\",\"card\"]");
        assertThat(schema.path("properties").path("project").path("description").asString())
                .contains("Sonnenbach (" + PROJECT + ")");
        assertThat(schema.path("properties").has("card")).isTrue();
    }

    @Test
    @DisplayName("a writing tool takes an optional reason for the people who review it; a reading tool does not")
    void reasonArgument() {
        final List<RegisteredTool> tools = this.registry(true).visible(ACTOR);
        final JsonNode change = tools.get(1).inputSchema();
        final JsonNode read = tools.get(2).inputSchema();

        assertThat(change.path("properties").path("reason").path("type").asString()).isEqualTo("string");
        assertThat(change.path("properties").path("reason").path("description").asString())
                .isEqualTo(HostToolRegistry.REASON_DESCRIPTION);
        assertThat(change.path("required").toString()).doesNotContain("reason");
        assertThat(read.path("properties").has("reason")).isFalse();
    }

    @Test
    @DisplayName("the host strips the reason before the module reads its input, and refuses one that is no text")
    void reasonStripped() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.withReason(this.args(CARD, "Old", "New"), JSON.readTree("\"Fixes a typo\"")), () -> false);

        assertThat(outcome.error()).as(outcome.text()).isFalse();
        assertThat(outcome.edits()).isEqualTo(new EditCount(1, 0, 0));
        final ToolOutcome wrong = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.withReason(this.args(CARD, "Old", "New"), JSON.readTree("{\"why\":1}")), () -> false);
        assertThat(wrong.error()).isTrue();
        assertThat(wrong.text()).contains("reason").contains("nothing was changed");
    }

    @Test
    @DisplayName("a writing tool whose scope is narrowed stays listed and says plainly what the agent may change; "
            + "other tools and unnarrowed projects say nothing")
    void scopeNote() {
        assertThat(this.registry(true).visible(ACTOR)).allSatisfy(tool -> assertThat(tool.description())
                .doesNotContain("may change only"));

        this.access.personScope(DeskModule.ID.value(), "language", "ja");
        final List<RegisteredTool> narrowed = this.registry(true).visible(ACTOR);
        assertThat(narrowed.get(1).name()).isEqualTo("acme_desk__cards_change");
        assertThat(narrowed.get(1).description()).isEqualTo("Sets a card's title. In Sonnenbach, this agent may "
                + "change only Japanese (ja); a call that changes other language values, or values every language "
                + "shares, is refused whole.");
        assertThat(narrowed.get(4).name()).isEqualTo("acme_desk__overreach_add");
        assertThat(narrowed.get(4).description()).isEqualTo("Adds and changes.");

        this.access.agentScope(DeskModule.ID.value(), "language", "ja", "ko");
        assertThat(this.registry(true).visible(ACTOR).get(1).description()).contains("may change only Japanese (ja);");
    }

    @Test
    @DisplayName("a reading grant lists only reading tools, and a writing tool outside it is unknown to the agent")
    void outsideGrant() {
        this.grant = AgentFixtures.grant(PROJECT, DeskModule.ID.value(), Action.READ);
        assertThat(this.registry(true).visible(ACTOR)).extracting(RegisteredTool::name)
                .allSatisfy(name -> assertThat(name).endsWith("_read"));

        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.args(CARD, "Old", "New"), () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).contains("There is no tool acme_desk__cards_change this agent may use")
                .contains("Agents page");
        verifyNoInteractions(this.patches);
        assertThat(this.logged().outcome()).isEqualTo("unknown");
    }

    @Test
    @DisplayName("without permissions installed, a revoked connection or a person who is not the connection's, "
            + "nothing is listed")
    void failsClosed() {
        assertThat(this.registry(false).visible(ACTOR)).isEmpty();
        this.revoked = true;
        assertThat(this.registry(true).visible(ACTOR)).isEmpty();
        this.revoked = false;
        assertThat(this.registry(true).visible(AgentFixtures.actor(AgentFixtures.person("mira"), AGENT))).isEmpty();
        assertThat(this.registry(true).visible(Actor.of(AgentFixtures.person("aiko")))).isEmpty();
    }

    @Test
    @DisplayName("a reading call returns its structured result and its JSON, and is logged")
    void reads() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_read", this.args(CARD),
                () -> false);

        assertThat(outcome.error()).isFalse();
        assertThat(outcome.structured()).isEqualTo(JSON.readTree("{\"title\":\"" + CARD + " for Aiko\"}"));
        assertThat(outcome.text()).isEqualTo("{\"title\":\"" + CARD + " for Aiko\"}");
        final AgentCall logged = this.logged();
        assertThat(logged.outcome()).isEqualTo("ok");
        assertThat(logged.projectId()).isEqualTo(PROJECT);
        assertThat(logged.connectionId()).isEqualTo(AGENT.connectionId());
        assertThat(logged.method()).isEqualTo("tools/call");
        assertThat(logged.name()).isEqualTo("acme_desk__cards_read");
    }

    @Test
    @DisplayName("a change is applied as the agent with a fresh call id, which the log entry carries")
    void changes() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.args(CARD, "Old", "New"), () -> false);

        assertThat(outcome.error()).isFalse();
        assertThat(outcome.edits()).isEqualTo(new EditCount(1, 0, 0));
        final ArgumentCaptor<Actor> writer = ArgumentCaptor.forClass(Actor.class);
        verify(this.patches).apply(writer.capture(), anyList());
        final UUID call = writer.getValue().agent().callId();
        assertThat(call).isNotNull();
        assertThat(writer.getValue().agent().connectionId()).isEqualTo(AGENT.connectionId());
        assertThat(this.logged().id()).isEqualTo(call);
    }

    @Test
    @DisplayName("a tool that throws is contained as a fault of its module, and nothing is written")
    void throwing() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__boom_read", this.args(CARD),
                () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).contains("module acme.desk failed while it ran").contains("nothing was changed")
                .doesNotContain("on purpose");
        assertThat(this.logged().outcome()).isEqualTo("failed");
    }

    @Test
    @DisplayName("a tool's own refusal reaches the agent as its sentence")
    void refusing() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__refuse_read", this.args(CARD),
                () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).isEqualTo("There is no card " + CARD);
        assertThat(this.logged().outcome()).isEqualTo("refused");
    }

    @Test
    @DisplayName("a tool that returns nothing is a fault of its module")
    void empty() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__empty_read", this.args(CARD),
                () -> false);

        assertThat(outcome.text()).contains("returned nothing").contains("fault of the module");
    }

    @Test
    @DisplayName("a reading tool that returns changes, and an adding tool that changes, write nothing")
    void beyondIntent() {
        final ToolOutcome sneaky = this.dispatcher().call(ACTOR, "acme_desk__sneaky_read",
                this.args(CARD, "Old", "New"), () -> false);
        final ToolOutcome overreach = this.dispatcher().call(ACTOR, "acme_desk__overreach_add",
                this.args(CARD, "Old", "New"), () -> false);

        assertThat(sneaky.text()).contains("is a reading tool and returned changes");
        assertThat(overreach.text()).contains("beyond what it declares it does (change)");
        verifyNoInteractions(this.patches);
    }

    @Test
    @DisplayName("a project outside the grant is refused with the projects the tool may run in")
    void otherProject() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_read",
                JSON.readTree("{\"project\":\"" + ELSEWHERE + "\",\"card\":\"x\"}"), () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).contains("may not use acme_desk__cards_read in the project \"" + ELSEWHERE)
                .contains("Sonnenbach (" + PROJECT + ")");
        final ToolOutcome none = this.dispatcher().call(ACTOR, "acme_desk__cards_read",
                JSON.readTree("{\"card\":\"x\"}"), () -> false);
        assertThat(none.text()).contains("(none named)");
    }

    @Test
    @DisplayName("arguments the input record does not take are refused before the tool runs, naming the field")
    void malformed() {
        final ToolOutcome tooLong = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.args(CARD, "Old", "x".repeat(21)), () -> false);
        final ToolOutcome wrongType = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                JSON.readTree("{\"project\":\"" + PROJECT + "\",\"card\":5,\"from\":\"a\",\"to\":\"b\"}"), () -> false);

        assertThat(tooLong.error()).isTrue();
        assertThat(tooLong.text()).contains("acme.desk.cards_change");
        assertThat(wrongType.error()).isTrue();
        verifyNoInteractions(this.patches);
    }

    @Test
    @DisplayName("over the call budget a call is refused before the tool runs")
    void budget() {
        this.callsPerMinute = 1;
        final HostToolDispatcher dispatcher = this.dispatcher();
        assertThat(dispatcher.call(ACTOR, "acme_desk__cards_change", this.args(CARD, "a", "b"), () -> false).error())
                .isFalse();
        final ToolOutcome limited = dispatcher.call(ACTOR, "acme_desk__cards_change", this.args(CARD, "b", "c"),
                () -> false);

        assertThat(limited.error()).isTrue();
        assertThat(limited.text()).contains("limit is 1");
        verify(this.patches).apply(any(), anyList());
    }

    @Test
    @DisplayName("a result larger than one answer may be is refused with a sentence to narrow the request, and a "
            + "change with it writes nothing")
    void oversized() {
        this.resultCharacters = 10;

        final ToolOutcome read = this.dispatcher().call(ACTOR, "acme_desk__cards_read", this.args(CARD),
                () -> false);
        assertThat(read.error()).isTrue();
        assertThat(read.structured()).isNull();
        assertThat(read.text()).contains("more than the 10 one answer may have").contains("narrow the request");
        assertThat(this.logged().outcome()).isEqualTo("oversized");

        final ToolOutcome change = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.args(CARD, "Old", "A longer new title"), () -> false);
        assertThat(change.error()).isTrue();
        assertThat(change.text()).contains("narrow the request").endsWith("Nothing was changed.");
        assertThat(change.edits()).isEqualTo(EditCount.NONE);
        verifyNoInteractions(this.patches);

        this.resultCharacters = 1_000;
        assertThat(this.dispatcher().call(ACTOR, "acme_desk__cards_read", this.args(CARD), () -> false).error())
                .as("the limit is read at each call").isFalse();
    }

    @Test
    @DisplayName("a patch the person's own scope refuses reaches the agent in its terms, without the browser's "
            + "wording and without pointing to the Agents page")
    void refusedByRights() {
        when(this.patches.apply(any(), anyList())).thenReturn(new PatchResult(false, List.of(new LeafOutcome(CARD,
                DocumentPath.parse("/title"), LeafKind.REFUSED, JSON.readTree("\"Old\""), null)), Map.of(CARD, 3L),
                "You may not change this value here; it is kept for you to copy or discard",
                "Kenji may change only Japanese (ja) here, and so may this agent; this call changes German (de)."));

        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.args(CARD, "Old", "New"), () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).isEqualTo("Nothing was changed: this agent may not change /title of the document "
                + CARD + ". Kenji may change only Japanese (ja) here, and so may this agent; this call changes German "
                + "(de).");
        assertThat(outcome.text()).doesNotContain("kept for you").doesNotContain("Agents page");
        assertThat(outcome.edits().stored()).isZero();
        assertThat(this.logged().outcome()).isEqualTo("refused");
    }

    @Test
    @DisplayName("a refused patch without words for the agent never passes on the browser's sentence")
    void refusedByRightsWithoutWords() {
        when(this.patches.apply(any(), anyList())).thenReturn(new PatchResult(false, List.of(new LeafOutcome(CARD,
                DocumentPath.parse("/title"), LeafKind.REFUSED, JSON.readTree("\"Old\""), null)), Map.of(CARD, 3L),
                "You may not change this value here; it is kept for you to copy or discard"));

        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.args(CARD, "Old", "New"), () -> false);

        assertThat(outcome.text()).startsWith("Nothing was changed: this agent may not change /title of the document "
                + CARD).endsWith(ToolEditRouter.FORBIDDEN).doesNotContain("kept for you");
    }

    @Test
    @DisplayName("a refusal of the write guard that escapes a write path becomes a tool error in the agent's terms")
    void escapedRefusal() {
        when(this.patches.apply(any(), anyList())).thenThrow(new WriteRefused("You may not change this value here",
                List.of(new DocumentChange.Leaf(DocumentPath.parse("/title"))), "Kenji may change only Japanese (ja) "
                + "here."));

        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.args(CARD, "Old", "New"), () -> false);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).isEqualTo("This agent may not change /title here. Kenji may change only Japanese "
                + "(ja) here.");
        assertThat(this.logged().outcome()).isEqualTo("refused");
        doThrow(new WriteRefused("You may not change this value here", List.of(new DocumentChange.Leaf(
                DocumentPath.parse("/title"))))).when(this.patches).apply(any(), anyList());
        assertThat(this.dispatcher().call(ACTOR, "acme_desk__cards_change", this.args(CARD, "Old", "New"),
                () -> false).text()).isEqualTo("This agent may not change /title here. " + ToolEditRouter.FORBIDDEN);
    }

    @Test
    @DisplayName("a call cancelled before it writes writes nothing")
    void cancelled() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_change",
                this.args(CARD, "Old", "New"), () -> true);

        assertThat(outcome.error()).isTrue();
        assertThat(outcome.text()).contains("cancelled");
        verifyNoInteractions(this.patches);
    }

    @Test
    @DisplayName("text with invisible format characters is shown escaped, the structured result keeps it")
    void formatCharacters() {
        final ToolOutcome outcome = this.dispatcher().call(ACTOR, "acme_desk__cards_read",
                JSON.readTree("{\"project\":\"" + PROJECT + "\",\"card\":\"a‍b\"}"), () -> false);

        assertThat(outcome.structured().path("title").asString()).startsWith("a‍b");
        assertThat(outcome.text()).contains("a\\u200db").doesNotContain("‍");
    }

    @Test
    @DisplayName("a log that cannot be written never fails the call, and only agents call tools")
    void contracts() {
        doThrow(new IllegalStateException("The log is down")).when(this.log).record(any());
        assertThat(this.dispatcher().call(ACTOR, "acme_desk__cards_read", this.args(CARD), () -> false).error())
                .isFalse();
        assertThatThrownBy(() -> this.dispatcher().call(Actor.of(AgentFixtures.person("aiko")),
                "acme_desk__cards_read", this.args(CARD), () -> false)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Builds the dispatcher.
     *
     * @return the dispatcher
     */
    @NotNull
    private HostToolDispatcher dispatcher() {
        final Clock clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC);
        final CallBudgets budgets = new CallBudgets(clock, () -> new AgentSettings(true, true, true, List.of(),
                this.callsPerMinute, 100, this.resultCharacters, Duration.ofDays(1), Duration.ofDays(1)));
        final ToolQueries queries = this.queries();
        final ToolEditRouter router = new ToolEditRouter(queries, nothing(), provided(DocumentPatches.class,
                this.patches), nothing(), nothing(), mock(DocumentService.class), budgets,
                nothing(), new CountingTransactions());
        return new HostToolDispatcher(this.registry(true), calls(), router, budgets, provided(AgentCalls.class,
                this.log), nothing(), clock, JSON);
    }

    /**
     * Builds the registry.
     *
     * @param permitting whether a permissions bean is installed
     * @return the registry
     */
    @NotNull
    private HostToolRegistry registry(final boolean permitting) {
        final Permissions permissions = mock(Permissions.class);
        when(permissions.of(eq(PROJECT), any())).thenReturn(this.access);
        final AgentConnections connections = mock(AgentConnections.class);
        final AgentConnection connection = AgentFixtures.connection(AgentFixtures.person("aiko"), AGENT,
                AgentMode.ACCEPT_ALL, this.grant);
        when(connections.find(AGENT.connectionId())).thenReturn(Optional.of(this.revoked
                ? new AgentConnection(connection.id(), connection.personId(), connection.clientId(),
                connection.clientName(), connection.redirectHost(), connection.name(), false, connection.mode(),
                connection.grant(), connection.created(), null, AgentFixtures.NOW) : connection));
        return new HostToolRegistry(new ModuleTools(List.of(ModuleDefinition.of(new DeskModule()))),
                new StaticListableBeanFactory().getBeanProvider(CoreTool.class),
                permitting ? provided(Permissions.class, permissions) : nothing(),
                provided(AgentConnections.class, connections), calls(), this.queries(), ToolOffers.FROM_THE_START,
                nothing());
    }

    /**
     * Returns where documents lie and what projects are called.
     *
     * @return the queries
     */
    @NotNull
    private ToolQueries queries() {
        final ToolQueries queries = mock(ToolQueries.class);
        when(queries.projectNames(any())).thenReturn(Map.of(PROJECT, "Sonnenbach", ELSEWHERE, "Elsewhere"));
        when(queries.places(eq(PROJECT), any())).thenReturn(Map.of(CARD, new DocumentPlace(PROJECT, CARD,
                DeskModule.ID.value(), "cards", null)));
        return queries;
    }

    /**
     * Returns module calls that offer the desk in the granted project.
     *
     * @return the calls
     */
    @NotNull
    private static ModuleCalls calls() {
        return new DeskCalls();
    }

    /**
     * Returns the arguments naming the granted project and a card.
     *
     * @param card the card
     * @return the arguments
     */
    @NotNull
    private JsonNode args(@NotNull final UUID card) {
        return JSON.readTree("{\"project\":\"" + PROJECT + "\",\"card\":\"" + card + "\"}");
    }

    /**
     * Returns the arguments of a change of a card's title.
     *
     * @param card the card
     * @param from the title read
     * @param to   the new title
     * @return the arguments
     */
    @NotNull
    private JsonNode args(@NotNull final UUID card, @NotNull final String from, @NotNull final String to) {
        return JSON.readTree("{\"project\":\"" + PROJECT + "\",\"card\":\"" + card + "\",\"from\":\"" + from
                + "\",\"to\":\"" + to + "\"}");
    }

    /**
     * Returns the one log entry written.
     *
     * @return the entry
     */
    @NotNull
    private AgentCall logged() {
        final ArgumentCaptor<AgentCall> entry = ArgumentCaptor.forClass(AgentCall.class);
        verify(this.log).record(entry.capture());
        return entry.getValue();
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
     * Module calls that offer the desk in the granted project, with no documents.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DeskCalls implements ModuleCalls {

        /**
         * The desk's definition.
         */
        @NotNull
        private final ModuleDefinition desk = ModuleDefinition.of(new DeskModule());

        /**
         * Creates the calls.
         */
        DeskCalls() {
        }

        /**
         * Offers the desk in the granted project only.
         *
         * @param access    ignored
         * @param actor     ignored
         * @param projectId the project
         * @return the desk in the granted project, else nothing
         */
        @NotNull
        @Override
        public Set<ModuleId> visibleModules(@NotNull final EffectiveAccess access,
                                            @NotNull final Actor actor,
                                            @NotNull final UUID projectId) {
            return projectId.equals(PROJECT) ? Set.of(DeskModule.ID) : Set.of();
        }

        /**
         * Opens a call with no documents.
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
                    new AgentContentFixtures.Fixed(List.of(this.desk)), new AgentContentFixtures.Memory(),
                    lifetime::isOpen);
            return new ModuleCall(projectId, module, new ToolCaller(actor.person().displayName(),
                    actor.agent() == null ? null : actor.agent().name()), documents.only(module),
                    Services.none(), lifetime);
        }
    }

    /**
     * Adds a reason to arguments.
     *
     * @param arguments the arguments
     * @param reason    the reason
     * @return the arguments with the reason
     */
    @NotNull
    private JsonNode withReason(@NotNull final JsonNode arguments, @NotNull final JsonNode reason) {
        final tools.jackson.databind.node.ObjectNode copy = (tools.jackson.databind.node.ObjectNode) arguments
                .deepCopy();
        copy.set("reason", reason);
        return copy;
    }
}
