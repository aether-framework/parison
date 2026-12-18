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

package de.splatgames.parison.server.content.suggestion;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.history.revert.AgentRevert;
import de.splatgames.parison.server.content.history.revert.RevertPreview;
import de.splatgames.parison.server.content.history.revert.RevertScope;
import de.splatgames.parison.server.content.history.revert.RevertWindow;
import de.splatgames.parison.server.content.live.agent.AgentLive;
import de.splatgames.parison.server.content.live.agent.LiveSubmitResult;
import de.splatgames.parison.server.content.live.agent.SubmittedOp;
import de.splatgames.parison.server.content.live.parts.PartOps;
import de.splatgames.parison.server.content.live.service.LiveOp;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.content.suggestion.service.AcceptOutcome;
import de.splatgames.parison.server.content.suggestion.service.AcceptResult;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.SuggestionService;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Fixed cases of suggestions: objects, whole documents and values accepted, refused and gone stale; who sees and
 * decides them; the same agent replacing its own suggestion and two agents' suggestions on one place; a revoked
 * agent; the project policy; the undo of an accepted suggestion; staleness noticed after a save and after an
 * agent's live painting without anyone reading; and the REST API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(SuggestionRig.Beans.class)
final class SuggestionScenarioTest {

    /**
     * The modules the documents come from.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Makes the names of every test unique.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * Reads JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Builds JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * A pin's id.
     */
    private static final String WELL = "019a0000-0000-7000-8000-0000000000d1";

    /**
     * The port the server listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Keeps and decides suggestions.
     */
    @Autowired
    private Suggestions suggestions;

    /**
     * Applies the people's live operations.
     */
    @Autowired
    private PartOps ops;

    /**
     * The suggestion service itself, for the check the stale tracking runs after a change.
     */
    @Autowired
    private SuggestionService service;

    /**
     * Applies the agents' live operations.
     */
    @Autowired
    private AgentLive agents;

    /**
     * Reads and changes documents.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Finds documents.
     */
    @Autowired
    private DocumentRepository rows;

    /**
     * Sets the project's agent policy.
     */
    @Autowired
    private AgentPolicyService policies;

    /**
     * Undoes an agent's work.
     */
    @Autowired
    private AgentRevert reverts;

    /**
     * Finds the people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Reads parts and switches agents on.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agent connections the server knows.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The owner, behind the agent.
     */
    private UserEntity olga;

    /**
     * An editor.
     */
    private UserEntity mira;

    /**
     * A viewer.
     */
    private UserEntity vera;

    /**
     * Someone who is not in the project.
     */
    private UserEntity stranger;

    /**
     * Olga's browser.
     */
    private HttpTestClient olgas;

    /**
     * Mira's browser.
     */
    private HttpTestClient miras;

    /**
     * The project.
     */
    private UUID project;

    /**
     * The canvas.
     */
    private UUID canvas;

    /**
     * A sheet stored whole.
     */
    private UUID sheet;

    /**
     * Olga's agent, suggesting first.
     */
    private AgentRef agent;

    /**
     * Mira's agent.
     */
    private AgentRef other;

    /**
     * Points the server at the test modules.
     *
     * @param registry the properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates the people, the project, the documents and the agents.
     */
    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = "ss" + RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.olgas = admin.createUser(this.port, "olga" + run);
        this.miras = admin.createUser(this.port, "mira" + run);
        admin.createUser(this.port, "vera" + run);
        admin.createUser(this.port, "stranger" + run);
        final String created = this.olgas.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Suggestion scenarios " + run))).location();
        assertThat(this.olgas.send("PUT", created + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.olgas.send("PUT", created + "/members/mira" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        assertThat(this.olgas.send("PUT", created + "/members/vera" + run, HttpTestClient.json(Map.of("role",
                "VIEWER"))).status()).isEqualTo(200);
        this.project = UUID.fromString(created.substring(created.lastIndexOf('/') + 1));
        this.canvas = this.create(created, "canvas", "Garden");
        this.sheet = this.create(created, "sheet", "Harbor");
        this.olga = this.users.findByUsername("olga" + run).orElseThrow();
        this.mira = this.users.findByUsername("mira" + run).orElseThrow();
        this.vera = this.users.findByUsername("vera" + run).orElseThrow();
        this.stranger = this.users.findByUsername("stranger" + run).orElseThrow();
        SuggestionRig.switchAgents(this.jdbc, true);
        this.agent = SuggestionRig.connect(this.connections, this.olga, this.project.toString(),
                ContributorFixture.ID, "Gärtner " + run, AgentMode.SUGGEST_FIRST, false);
        this.other = SuggestionRig.connect(this.connections, this.mira, this.project.toString(),
                ContributorFixture.ID, "Lektor " + run, AgentMode.ACCEPT_ALL, false);
    }

    /**
     * Switches agents off again.
     */
    @AfterEach
    void switchAgentsOff() {
        SuggestionRig.switchAgents(this.jdbc, false);
    }

    @Test
    @DisplayName("an object proposed, changed and deleted lands only when accepted, and a changed base makes it stale")
    void objects() {
        final Suggestion create = this.suggestObject("objects.create", null,
                "\"object\":{\"name\":\"Well\",\"x\":10,\"y\":10}");
        assertThat(this.pin(WELL)).as("a pending object never appears").isNull();
        assertThat(this.accept(this.mira, create).outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        final JsonNode well = this.pin(WELL);
        assertThat(well == null ? null : well.path("name").asString()).isEqualTo("Well");

        final Suggestion rename = this.suggestObject("objects.update", "{\"name\":\"Well\"}",
                "\"changes\":{\"name\":\"Old well\"}");
        this.personObject(this.mira, "objects.update", "\"changes\":{\"name\":\"Mira's well\"},\"base\":{\"name\":"
                + "\"Well\"}");
        final AcceptResult stale = this.accept(this.olga, rename);
        assertThat(stale.outcome()).isEqualTo(AcceptOutcome.STALE);
        assertThat(stale.suggestion().status()).isEqualTo(SuggestionStatus.STALE);
        assertThat(java.util.Objects.requireNonNull(this.pin(WELL)).path("name").asString()).isEqualTo("Mira's well");
        assertThat(this.accept(this.olga, rename).outcome()).as("a stale suggestion stays stale")
                .isEqualTo(AcceptOutcome.STALE);

        final Suggestion delete = this.suggestObject("objects.delete", java.util.Objects.requireNonNull(
                this.pin(WELL)).toString(), "");
        assertThat(this.accept(this.mira, delete).outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.pin(WELL)).isNull();
    }

    @Test
    @DisplayName("an object the same agent proposed and then changes stays one proposal; deleting it withdraws it")
    void objectsFoldIntoTheirProposal() {
        final Suggestion create = this.suggestObject("objects.create", null,
                "\"object\":{\"name\":\"Bench\",\"x\":20,\"y\":20}");
        final Suggestion folded = this.suggestObject("objects.update", "{\"name\":\"Bench\"}",
                "\"changes\":{\"name\":\"Long bench\"}");
        assertThat(this.suggestions.find(Actor.of(this.olga), create.id())).isEmpty();
        assertThat(folded.proposed().path("kind").asString()).isEqualTo("objects.create");
        assertThat(folded.proposed().path("data").path("object").path("name").asString()).isEqualTo("Long bench");
        final Suggestion withdrawn = this.suggestObject("objects.delete", "{\"name\":\"Long bench\"}", "");
        assertThat(withdrawn.id()).isEqualTo(folded.id());
        assertThat(withdrawn.status()).isEqualTo(SuggestionStatus.REJECTED);
        assertThat(this.suggestions.open(Actor.of(this.olga), this.project, this.canvas)).isEmpty();
    }

    @Test
    @DisplayName("documents renamed, created and deleted wait for acceptance, and a newer version makes them stale")
    void documents() {
        final long version = this.rows.findById(this.sheet).orElseThrow().version();
        final Suggestion rename = this.suggestDocument(this.sheet, "rename", version, NODES.objectNode()
                .put("name", "Harbour"));
        assertThat(this.rows.findById(this.sheet).orElseThrow().name()).isEqualTo("Harbor");
        assertThat(this.accept(this.mira, rename).outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.rows.findById(this.sheet).orElseThrow().name()).isEqualTo("Harbour");

        final ObjectNode proposed = NODES.objectNode().put("type", ContributorFixture.ID + ":sheet").put("name",
                "Lighthouse");
        proposed.putNull("folder");
        proposed.set("content", this.documents.read(this.project, this.sheet, this.olga).content());
        final Suggestion create = this.suggestions.propose(this.agentActor(), new SuggestionDraft(this.project,
                null, SuggestionKind.DOCUMENT, NODES.objectNode().put("action", "create"), null, proposed, null));
        assertThat(this.suggestions.open(Actor.of(this.vera), this.project, null)).extracting(Suggestion::id)
                .contains(create.id());
        final AcceptResult created = this.accept(this.olga, create);
        assertThat(created.outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(created.suggestion().documentId()).isNotNull();
        assertThat(this.rows.findById(created.suggestion().documentId()).orElseThrow().name())
                .isEqualTo("Lighthouse");

        final long now = this.rows.findById(this.sheet).orElseThrow().version();
        final Suggestion delete = this.suggestDocument(this.sheet, "delete", now, NODES.objectNode());
        this.saveTitle(this.mira, "Changed meanwhile");
        assertThat(this.accept(this.olga, delete).outcome()).isEqualTo(AcceptOutcome.STALE);
        assertThat(this.rows.findById(this.sheet)).isPresent();
    }

    @Test
    @DisplayName("an agent's new suggestion replaces its own; two agents' coexist, and accepting one stales the other")
    void replacingAndCoexisting() {
        final String title = this.title();
        final Suggestion first = this.suggestTitle(this.agentActor(), title, "First");
        final Suggestion second = this.suggestTitle(this.agentActor(), title, "Second");
        assertThat(this.suggestions.find(Actor.of(this.olga), first.id())).isEmpty();
        final Suggestion others = this.suggestTitle(new Actor(this.mira, this.other.withCall(UUID.randomUUID())),
                title, "Other");
        assertThat(this.suggestions.open(Actor.of(this.olga), this.project, this.sheet)).extracting(Suggestion::id)
                .containsExactly(second.id(), others.id());

        assertThat(this.accept(this.mira, second).outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.title()).isEqualTo("Second");
        assertThat(this.suggestions.find(Actor.of(this.olga), others.id())).get().extracting(Suggestion::status)
                .isEqualTo(SuggestionStatus.STALE);
        assertThat(this.accept(this.olga, others).outcome()).isEqualTo(AcceptOutcome.STALE);
        assertThat(this.title()).isEqualTo("Second");
        assertThat(this.suggestions.clearStale(Actor.of(this.olga), this.project, this.sheet)).isEqualTo(1);
        assertThat(this.suggestions.open(Actor.of(this.olga), this.project, this.sheet)).isEmpty();
    }

    @Test
    @DisplayName("people who may read see suggestions, agents only their own; only people who may change decide them")
    void whoSeesAndDecides() {
        final Suggestion mine = this.suggestTitle(this.agentActor(), this.title(), "Mine");
        final Suggestion theirs = this.suggestTitle(new Actor(this.mira, this.other.withCall(UUID.randomUUID())),
                this.title(), "Theirs");
        assertThat(this.suggestions.open(Actor.of(this.vera), this.project, this.sheet)).hasSize(2);
        assertThat(this.suggestions.open(Actor.of(this.stranger), this.project, this.sheet)).isEmpty();
        assertThat(this.suggestions.find(Actor.of(this.stranger), mine.id())).isEmpty();
        assertThat(this.suggestions.open(this.agentActor(), this.project, this.sheet)).extracting(Suggestion::id)
                .containsExactly(mine.id());
        assertThat(this.suggestions.find(this.agentActor(), theirs.id())).isEmpty();

        assertThat(status(() -> this.suggestions.accept(this.agentActor(), mine.id()))).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(status(() -> this.suggestions.accept(Actor.of(this.stranger), mine.id())))
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.accept(this.vera, mine).outcome()).as("a viewer may not change the sheet")
                .isEqualTo(AcceptOutcome.REFUSED);
        assertThat(status(() -> this.suggestions.reject(Actor.of(this.vera), mine.id())))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(status(() -> this.suggestions.reject(this.agentActor(), theirs.id())))
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.suggestions.reject(this.agentActor(), mine.id()).status()).as("an agent withdraws its own")
                .isEqualTo(SuggestionStatus.REJECTED);
        assertThat(this.title()).isNotEqualTo("Mine").isNotEqualTo("Theirs");
    }

    @Test
    @DisplayName("a project can require someone else to accept, and a revoked agent's suggestion is taken over")
    void policyAndRevocation() {
        this.policies.change(this.olga, this.project, AgentMode.ACCEPT_ALL, EnumSet.allOf(Action.class), true, false);
        final Suggestion first = this.suggestTitle(this.agentActor(), this.title(), "Needs Mira");
        final AcceptResult own = this.accept(this.olga, first);
        assertThat(own.outcome()).isEqualTo(AcceptOutcome.REFUSED);
        assertThat(own.suggestion().status()).isEqualTo(SuggestionStatus.OPEN);
        assertThat(this.accept(this.mira, first).outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        this.policies.change(this.olga, this.project, AgentMode.ACCEPT_ALL, EnumSet.allOf(Action.class), false, false);

        final Suggestion waiting = this.suggestTitle(this.agentActor(), this.title(), "After revoke");
        final Suggestion gate = this.suggestObject("objects.create", null,
                "\"object\":{\"name\":\"Gate\",\"x\":1,\"y\":1}");
        this.connections.revokeNow(this.agent.connectionId());
        assertThat(this.accept(this.vera, waiting).outcome()).as("taking a suggestion over needs the person's own "
                + "right to change the place").isEqualTo(AcceptOutcome.REFUSED);
        assertThat(this.title()).isEqualTo("Needs Mira");
        final AcceptResult taken = this.accept(this.olga, waiting);
        assertThat(taken.outcome()).as(String.valueOf(taken.message())).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.title()).isEqualTo("After revoke");
        assertThat(taken.suggestion().decidedBy()).isEqualTo(this.olga.id());
        assertThat(taken.suggestion().connectionId()).as("the suggestion keeps who suggested it")
                .isEqualTo(this.agent.connectionId());
        this.assertNewestTitleBy(this.olga, null);
        assertThat(this.accept(this.mira, gate).outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.pin(WELL)).as("a revoked agent's object lands as the accepting person's").isNotNull();
        assertThat(this.jdbc.queryForObject("select count(*) from document_part_revision where document_id = ? and "
                + "agent_connection_id is not null", Integer.class, this.canvas)).as("no part revision names the "
                + "revoked agent as its writer").isZero();

        final Suggestion more = this.suggestTitle(this.agentActor(), this.title(), "Later");
        this.suggestObject("objects.update", "{\"name\":\"Gate\"}", "\"changes\":{\"name\":\"Old gate\"}");
        assertThat(status(() -> this.suggestions.rejectAll(Actor.of(this.mira), this.agent.connectionId())))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(this.suggestions.rejectAll(Actor.of(this.olga), this.agent.connectionId())).isEqualTo(2);
        assertThat(this.suggestions.find(Actor.of(this.olga), more.id())).get().extracting(Suggestion::status)
                .isEqualTo(SuggestionStatus.REJECTED);
    }

    @Test
    @DisplayName("a narrowed agent's suggestion is taken over by the accepting person, within their own rights")
    void narrowedAgentsSuggestionIsTakenOver() {
        final Actor lektor = new Actor(this.mira, this.other.withCall(UUID.randomUUID()));
        final Suggestion narrowed = this.suggestTitle(lektor, this.title(), "Narrowed");
        this.policies.change(this.olga, this.project, AgentMode.ACCEPT_ALL, EnumSet.of(Action.READ, Action.ADD),
                false, false);
        assertThat(this.accept(this.vera, narrowed).outcome()).isEqualTo(AcceptOutcome.REFUSED);
        final AcceptResult taken = this.accept(this.olga, narrowed);
        assertThat(taken.outcome()).as(String.valueOf(taken.message())).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.title()).isEqualTo("Narrowed");
        this.assertNewestTitleBy(this.olga, null);

        this.policies.change(this.olga, this.project, AgentMode.ACCEPT_ALL, EnumSet.allOf(Action.class), false, false);
        final Suggestion live = this.suggestTitle(new Actor(this.mira, this.other.withCall(UUID.randomUUID())),
                "Narrowed", "Live again");
        assertThat(this.accept(this.olga, live).outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        this.assertNewestTitleBy(this.mira, this.other.connectionId());
    }

    /**
     * Checks who the newest history row of the sheet's title names.
     *
     * @param person the person in the row
     * @param agent  the agent's connection in the row, or {@code null} for none
     */
    private void assertNewestTitleBy(@NotNull final UserEntity person, @Nullable final UUID agent) {
        final Map<String, Object> row = this.jdbc.queryForMap("select user_id, agent_connection_id from "
                + "content_change where document_id = ? and path = '/title' order by revision desc, changed_at desc "
                + "limit 1", this.sheet);
        assertThat(row.get("user_id")).isEqualTo(person.id());
        assertThat(row.get("agent_connection_id")).isEqualTo(agent);
    }

    @Test
    @DisplayName("an accepted suggestion is written as the agent's, with its call, and the agent's undo takes it back")
    void acceptedIsUndoable() {
        final String before = this.title();
        final Suggestion suggestion = this.suggestTitle(this.agentActor(), before, "Bot's title");
        final AcceptResult accepted = this.accept(this.mira, suggestion);
        assertThat(accepted.outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(accepted.suggestion().acceptedVersion()).isEqualTo(this.rows.findById(this.sheet).orElseThrow()
                .version());
        assertThat(this.jdbc.queryForObject("select count(*) from content_change where document_id = ? and "
                        + "agent_connection_id = ? and agent_call_id = ?", Integer.class, this.sheet,
                this.agent.connectionId(), suggestion.callId())).isPositive();
        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.ALL, this.sheet);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.olga), scope);
        assertThat(this.reverts.run(Actor.of(this.olga), scope, preview.token()).ran()).isTrue();
        assertThat(this.title()).isEqualTo(before);
    }

    @Test
    @DisplayName("suggestions turn stale soon after a save or an agent's live painting, without anyone reading them")
    void staleWithoutReading() {
        final Suggestion title = this.suggestTitle(this.agentActor(), this.title(), "Watched");
        this.saveTitle(this.mira, "Saved over");
        this.awaitStatus(title.id(), SuggestionStatus.STALE);

        final Suggestion tiles = this.suggestions.propose(this.agentActor(), new SuggestionDraft(this.project,
                this.canvas, SuggestionKind.CELLS, NODES.objectNode().put("part", "tiles").put("layer", "ground")
                .put("x", 0).put("y", 0), MAPPER.readTree("[1,1,0,2,1,0]"), MAPPER.readTree("[1,1,5,2,1,5]"),
                null));
        assertThat(tiles.status()).isEqualTo(SuggestionStatus.OPEN);
        final LiveSubmitResult painted = this.agents.submit(new Actor(this.mira, this.other.withCall(
                UUID.randomUUID())), this.canvas, List.of(new SubmittedOp("grid.set", MAPPER.readTree(
                "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"m1\",\"cells\":[2,1,7]}"))));
        assertThat(painted.applied()).as(painted.toString()).isTrue();
        this.awaitStatus(tiles.id(), SuggestionStatus.STALE);
    }

    @ParameterizedTest(name = "stale tracking ran first: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("an outdated suggestion is stale to accepting its call and to a new proposal, marked yet or not")
    void outdatedWhetherMarkedOrNot(final boolean marked) {
        final UUID call = UUID.randomUUID();
        final Suggestion first = this.suggestTitle(new Actor(this.olga, this.agent.withCall(call)), this.title(),
                "First");
        this.saveTitle(this.mira, "Mira's title");
        this.markIf(marked, first);
        final List<AcceptResult> results = this.suggestions.acceptAll(Actor.of(this.mira), call, this.sheet);
        assertThat(results).as("accepting the call answers its outdated suggestion").hasSize(1);
        assertThat(results.getFirst().suggestion().id()).isEqualTo(first.id());
        assertThat(results.getFirst().outcome()).isEqualTo(AcceptOutcome.STALE);
        assertThat(this.title()).isEqualTo("Mira's title");

        final Suggestion second = this.suggestTitle(this.agentActor(), "Mira's title", "Second");
        this.saveTitle(this.mira, "Mira's second title");
        this.markIf(marked, second);
        final Suggestion third = this.suggestTitle(this.agentActor(), "Mira's second title", "Third");
        assertThat(third.status()).as("a fresh proposal never folds into an outdated one").isEqualTo(
                SuggestionStatus.OPEN);
        assertThat(java.util.Objects.requireNonNull(third.base()).asString()).isEqualTo("Mira's second title");
        assertThat(this.jdbc.queryForList("select status from suggestion where id = ?", String.class, second.id()))
                .as("the outdated proposal stays, stale").containsExactly("STALE");
        final Map<UUID, SuggestionStatus> listed = new java.util.HashMap<>();
        this.suggestions.open(Actor.of(this.mira), this.project, this.sheet).forEach(suggestion -> listed.put(
                suggestion.id(), suggestion.status()));
        assertThat(listed).containsEntry(second.id(), SuggestionStatus.STALE)
                .containsEntry(third.id(), SuggestionStatus.OPEN);
        assertThat(this.accept(this.mira, third).outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.title()).isEqualTo("Third");
    }

    @Test
    @DisplayName("the REST API lists, accepts per call and rejects, in the shapes the web contract names")
    void restApi() {
        final String title = this.title();
        final UUID call = UUID.randomUUID();
        final Suggestion one = this.suggestions.propose(new Actor(this.olga, this.agent.withCall(call)),
                new SuggestionDraft(this.project, this.sheet, SuggestionKind.PATH, NODES.objectNode().put("path",
                        "/title"), NODES.stringNode(title), NODES.stringNode("Via REST"), "Shorter"));
        final String base = "/api/v1/projects/" + this.project;
        final HttpTestClient.Answer listed = this.miras.send("GET", base + "/documents/" + this.sheet
                + "/suggestions", null);
        assertThat(listed.status()).isEqualTo(200);
        final JsonNode first = MAPPER.readTree(listed.body()).get(0);
        assertThat(first.path("id").asString()).isEqualTo(one.id().toString());
        assertThat(first.path("kind").asString()).isEqualTo("PATH");
        assertThat(first.path("target").path("path").asString()).isEqualTo("/title");
        assertThat(first.path("base").asString()).isEqualTo(title);
        assertThat(first.path("proposed").asString()).isEqualTo("Via REST");
        assertThat(first.path("reason").asString()).isEqualTo("Shorter");
        assertThat(first.path("status").asString()).isEqualTo("OPEN");
        assertThat(first.path("callId").asString()).isEqualTo(call.toString());
        assertThat(first.path("agent").path("connectionId").asString())
                .isEqualTo(this.agent.connectionId().toString());
        assertThat(first.path("agent").path("personId").asString()).isEqualTo(this.olga.id().toString());
        assertThat(this.miras.send("GET", base + "/suggestions", null).body()).contains(one.id().toString());

        final HttpTestClient.Answer accepted = this.miras.send("POST", base + "/suggestions/accept?call=" + call
                + "&document=" + this.sheet, null);
        assertThat(accepted.status()).as(accepted.body()).isEqualTo(200);
        final JsonNode answer = MAPPER.readTree(accepted.body()).path(one.id().toString());
        assertThat(answer.path("status").asString()).isEqualTo("accepted");
        assertThat(answer.path("version").asLong()).isEqualTo(this.rows.findById(this.sheet).orElseThrow()
                .version());
        assertThat(this.title()).isEqualTo("Via REST");

        final Suggestion two = this.suggestTitle(this.agentActor(), "Via REST", "Rejected");
        assertThat(this.miras.send("POST", base + "/suggestions/" + two.id() + "/reject", null).status())
                .isEqualTo(204);
        assertThat(this.miras.send("POST", base + "/suggestions/" + two.id() + "/accept", null).body())
                .contains("refused");
        assertThat(this.miras.send("POST", "/api/v1/projects/" + UUID.randomUUID() + "/suggestions/" + two.id()
                + "/reject", null).status()).isEqualTo(404);
        assertThat(this.miras.send("GET", base + "/suggestions?limit=0", null).status()).isEqualTo(422);
        assertThat(this.miras.send("POST", base + "/suggestions/clear-stale?document=" + this.sheet, null).body())
                .contains("\"cleared\"");
    }

    @Test
    @DisplayName("accepting a call's suggestions in one project leaves the call's suggestions in another project open")
    void acceptingACallStaysInItsProject() {
        final String elsewhere = this.olgas.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Elsewhere " + UUID.randomUUID()))).location();
        assertThat(this.olgas.send("PUT", elsewhere + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        final UUID other = UUID.fromString(elsewhere.substring(elsewhere.lastIndexOf('/') + 1));
        final UUID otherSheet = this.create(elsewhere, "sheet", "Harbor elsewhere");
        final String otherTitle = this.documents.read(other, otherSheet, this.olga).content().path("title")
                .asString();
        final UUID call = UUID.randomUUID();
        final Actor inCall = new Actor(this.olga, this.agent.withCall(call));
        final Suggestion here = this.suggestions.propose(inCall, new SuggestionDraft(this.project, this.sheet,
                SuggestionKind.PATH, NODES.objectNode().put("path", "/title"), NODES.stringNode(this.title()),
                NODES.stringNode("Here"), null));
        final Suggestion there = this.suggestions.propose(inCall, new SuggestionDraft(other, otherSheet,
                SuggestionKind.PATH, NODES.objectNode().put("path", "/title"), NODES.stringNode(otherTitle),
                NODES.stringNode("There"), null));

        final HttpTestClient.Answer accepted = this.olgas.send("POST", "/api/v1/projects/" + this.project
                + "/suggestions/accept?call=" + call, null);

        assertThat(accepted.status()).as(accepted.body()).isEqualTo(200);
        assertThat(MAPPER.readTree(accepted.body()).path(here.id().toString()).path("status").asString())
                .isEqualTo("accepted");
        assertThat(this.title()).isEqualTo("Here");
        assertThat(this.suggestions.find(Actor.of(this.olga), there.id()).orElseThrow().status())
                .isEqualTo(SuggestionStatus.OPEN);
        assertThat(this.documents.read(other, otherSheet, this.olga).content().path("title").asString())
                .isEqualTo(otherTitle);
    }

    /**
     * Runs the check the stale tracking runs after a change, when asked to, and waits until it marked a suggestion
     * stale; otherwise leaves the suggestion as the change left it, not yet marked.
     *
     * @param marked     whether the stale tracking runs first
     * @param suggestion the suggestion the change made outdated
     */
    private void markIf(final boolean marked, @NotNull final Suggestion suggestion) {
        if (marked) {
            this.service.refresh(this.sheet);
            this.awaitStatus(suggestion.id(), SuggestionStatus.STALE);
        }
    }

    /**
     * Waits, at most ten seconds, until a suggestion has a status, without reading through the service.
     *
     * @param id     the suggestion
     * @param status the status
     */
    private void awaitStatus(@NotNull final UUID id, @NotNull final SuggestionStatus status) {
        final Instant deadline = Instant.now().plus(Patience.of(Duration.ofSeconds(10)));
        while (true) {
            final String now = this.jdbc.queryForObject("select status from suggestion where id = ?", String.class,
                    id);
            if (status.name().equals(now)) {
                return;
            }
            assertThat(Instant.now()).as("the suggestion " + id + " is still " + now).isBefore(deadline);
            try {
                Thread.sleep(25);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while waiting", interrupted);
            }
        }
    }

    /**
     * Returns the agent acting in a call of its own.
     *
     * @return the actor
     */
    @NotNull
    private Actor agentActor() {
        return new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
    }

    /**
     * Lets the agent suggest a change of the sheet's title.
     *
     * @param agent    the agent
     * @param base     the title read
     * @param proposed the new title
     * @return the suggestion
     */
    @NotNull
    private Suggestion suggestTitle(@NotNull final Actor agent, @NotNull final String base,
                                    @NotNull final String proposed) {
        return this.suggestions.propose(agent, new SuggestionDraft(this.project, this.sheet, SuggestionKind.PATH,
                NODES.objectNode().put("path", "/title"), NODES.stringNode(base), NODES.stringNode(proposed), null));
    }

    /**
     * Lets the agent suggest a change of the sheet as a whole.
     *
     * @param document the document
     * @param action   the action
     * @param version  the version read
     * @param proposed the details
     * @return the suggestion
     */
    @NotNull
    private Suggestion suggestDocument(@NotNull final UUID document, @NotNull final String action,
                                       final long version, @NotNull final ObjectNode proposed) {
        return this.suggestions.propose(this.agentActor(), new SuggestionDraft(this.project, document,
                SuggestionKind.DOCUMENT, NODES.objectNode().put("action", action), NODES.objectNode()
                .put("version", version), proposed, null));
    }

    /**
     * Lets the agent suggest an operation on the well pin of the markers layer.
     *
     * @param kind the operation's kind
     * @param base the fields read as JSON text, or {@code null} for a creation
     * @param rest the rest of the payload, without the leading comma
     * @return the suggestion
     */
    @NotNull
    private Suggestion suggestObject(@NotNull final String kind, @Nullable final String base,
                                     @NotNull final String rest) {
        final ObjectNode proposed = NODES.objectNode().put("kind", kind);
        proposed.set("data", MAPPER.readTree("{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + WELL + "\""
                + (rest.isEmpty() ? "" : "," + rest) + "}"));
        return this.suggestions.propose(this.agentActor(), new SuggestionDraft(this.project, this.canvas,
                SuggestionKind.OBJECT, NODES.objectNode().put("part", "pins").put("layer", "markers").put("id", WELL),
                base == null ? null : MAPPER.readTree(base), proposed, null));
    }

    /**
     * Applies a person's operation on the well pin.
     *
     * @param person the person
     * @param kind   the operation's kind
     * @param rest   the rest of the payload, without the leading comma
     */
    private void personObject(@NotNull final UserEntity person, @NotNull final String kind,
                              @NotNull final String rest) {
        this.ops.apply(new LiveOp(this.project, this.canvas, new LivePerson(person.id(), person.username(),
                person.displayName()), kind, MAPPER.readTree("{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                + WELL + "\"," + rest + "}")));
    }

    /**
     * Accepts a suggestion as a person.
     *
     * @param person     the person
     * @param suggestion the suggestion
     * @return what accepting did
     */
    @NotNull
    private AcceptResult accept(@NotNull final UserEntity person, @NotNull final Suggestion suggestion) {
        return this.suggestions.accept(Actor.of(person), suggestion.id());
    }

    /**
     * Reads the well pin, wherever its bucket.
     *
     * @param id the pin's id
     * @return the pin, or {@code null}
     */
    @Nullable
    private JsonNode pin(@NotNull final String id) {
        for (final String content : this.jdbc.queryForList("select content from document_part where document_id = ? "
                + "and part_key like 'pins/markers/%'", String.class, this.canvas)) {
            final JsonNode bucket = MAPPER.readTree(content);
            if (bucket.has(id)) {
                return bucket.get(id);
            }
        }
        return null;
    }

    /**
     * Reads the sheet's title.
     *
     * @return the title
     */
    @NotNull
    private String title() {
        return this.documents.read(this.project, this.sheet, this.olga).content().path("title").asString();
    }

    /**
     * Saves the sheet with a new title as a person, as a whole save.
     *
     * @param person the person
     * @param title  the title
     */
    private void saveTitle(@NotNull final UserEntity person, @NotNull final String title) {
        final var read = this.documents.read(this.project, this.sheet, person);
        final ObjectNode content = (ObjectNode) read.content().deepCopy();
        content.put("title", title);
        this.documents.replace(this.project, this.sheet, content, read.document().dataVersion(),
                read.document().version(), de.splatgames.parison.server.content.history.service.ContentChangeKind.EDIT,
                false, null, null, person);
    }

    /**
     * Creates a document of the contributor module.
     *
     * @param projectPath the project's address
     * @param type        the type
     * @param name        the name
     * @return the document's id
     */
    @NotNull
    private UUID create(@NotNull final String projectPath, @NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = this.olgas.send("POST", projectPath + "/documents", HttpTestClient.json(
                Map.of("module", ContributorFixture.ID, "type", type, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.location().substring(created.location().lastIndexOf('/') + 1));
    }

    /**
     * Makes a statement that returns something into work.
     *
     * @param <T>  the result's type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Work<T> {

        /**
         * Does the work.
         *
         * @return the result
         */
        @Nullable
        T run();
    }

    /**
     * Runs work that should be refused and returns the status it was refused with.
     *
     * @param work the work
     * @param <T>  the result's type
     * @return the status
     */
    @NotNull
    private static <T> HttpStatus status(@NotNull final Work<T> work) {
        try {
            work.run();
        } catch (final ApiException refused) {
            return refused.status();
        }
        throw new AssertionError("the work was not refused");
    }
}
