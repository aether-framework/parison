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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.LeafKind;
import de.splatgames.parison.server.content.document.patch.LeafOutcome;
import de.splatgames.parison.server.content.document.patch.LeafRefusal;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.release.HeldDocuments;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.history.dto.HistoryViews;
import de.splatgames.parison.server.content.history.service.HistoryService;
import de.splatgames.parison.server.content.history.service.StrokeJournal;
import de.splatgames.parison.server.content.live.agent.AgentLive;
import de.splatgames.parison.server.content.live.agent.LiveSubmitResult;
import de.splatgames.parison.server.content.live.agent.SubmittedOp;
import de.splatgames.parison.server.content.live.parts.PartOps;
import de.splatgames.parison.server.content.live.service.LiveOp;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.content.suggestion.kind.SuggestionWriter;
import de.splatgames.parison.server.content.suggestion.service.AcceptOutcome;
import de.splatgames.parison.server.content.suggestion.service.AcceptResult;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The data safety of suggestions and agents' writes where several hands meet: an accept that races the agent's
 * withdrawal or replacement of the same suggestion, an agent's object change that names only some of the fields it
 * writes, an agent withdrawing its own suggestion, the history of an accepted suggestion, and the refusal of a value
 * that cannot be written where it lies.
 *
 * <p>The races are made deterministic with a suggestion writer that runs the agent's competing step just before it
 * writes, at the moment the two used to collide.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({SuggestionRig.Beans.class, SuggestionDataSafetyTest.Hooked.class})
final class SuggestionDataSafetyTest {

    /**
     * The directory the contributor fixture module is loaded from.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Makes each test's names unique.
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
     * The id of the pin the tests place.
     */
    private static final String WELL = "019a0000-0000-7000-8000-0000000000d1";

    /**
     * What the hooked writer runs once before its next write.
     */
    private static final AtomicReference<Runnable> BEFORE_WRITE = new AtomicReference<>();

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * The suggestions.
     */
    @Autowired
    private Suggestions suggestions;

    /**
     * The live part operations, for people's edits.
     */
    @Autowired
    private PartOps ops;

    /**
     * The live channel of agents.
     */
    @Autowired
    private AgentLive live;

    /**
     * The documents.
     */
    @Autowired
    private DocumentService documents;

    /**
     * The base-checked path patches.
     */
    @Autowired
    private DocumentPatches patches;

    /**
     * The history.
     */
    @Autowired
    private HistoryService history;

    /**
     * The accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * The database.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agent connections.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The person behind the agents.
     */
    private UserEntity olga;

    /**
     * Another editor of the project.
     */
    private UserEntity mira;

    /**
     * The project.
     */
    private UUID project;

    /**
     * A document stored in parts, with pins.
     */
    private UUID canvas;

    /**
     * A document stored whole, with a title.
     */
    private UUID sheet;

    /**
     * An agent of Olga's that suggests first.
     */
    private AgentRef agent;

    /**
     * An agent of Olga's that writes directly.
     */
    private AgentRef bold;

    /**
     * Registers the fixture modules.
     *
     * @param registry the properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates a project with Olga, Mira, a canvas, a sheet and two agents of Olga's.
     */
    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = "sd" + RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient olgas = admin.createUser(this.port, "olga" + run);
        admin.createUser(this.port, "mira" + run);
        final String created = olgas.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Safety " + run))).location();
        assertThat(olgas.send("PUT", created + "/modules/" + ContributorFixture.ID, null).status()).isEqualTo(200);
        assertThat(olgas.send("PUT", created + "/members/mira" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        this.project = UUID.fromString(created.substring(created.lastIndexOf('/') + 1));
        this.canvas = create(olgas, created, "canvas", "Garden");
        this.sheet = create(olgas, created, "sheet", "Harbor");
        this.olga = this.users.findByUsername("olga" + run).orElseThrow();
        this.mira = this.users.findByUsername("mira" + run).orElseThrow();
        SuggestionRig.switchAgents(this.jdbc, true);
        this.agent = SuggestionRig.connect(this.connections, this.olga, this.project.toString(),
                ContributorFixture.ID, "Gaertner " + run, AgentMode.SUGGEST_FIRST, false);
        this.bold = SuggestionRig.connect(this.connections, this.olga, this.project.toString(),
                ContributorFixture.ID, "Bold " + run, AgentMode.ACCEPT_ALL, false);
        BEFORE_WRITE.set(null);
    }

    /**
     * Removes the hook and switches agents off again.
     */
    @AfterEach
    void tearDown() {
        BEFORE_WRITE.set(null);
        SuggestionRig.switchAgents(this.jdbc, false);
    }

    @Test
    @DisplayName("an accept that has begun wins over the agent's withdrawal: written and recorded as accepted")
    void acceptBeatsAWithdrawalDuringTheWrite() {
        final Suggestion create = this.suggestObject("objects.create", null,
                "\"object\":{\"name\":\"Well\",\"x\":10,\"y\":10}");
        final AtomicReference<Suggestion> withdrawal = new AtomicReference<>();
        BEFORE_WRITE.set(() -> withdrawal.set(this.suggestObject("objects.delete",
                "{\"name\":\"Well\",\"x\":10,\"y\":10}", "")));

        final AcceptResult result = this.suggestions.accept(Actor.of(this.mira), create.id());

        final String status = this.status(create.id());
        assertThat(result.outcome() + " " + status + " " + (this.pin(WELL) != null))
                .as("an accepted change is written and recorded as accepted, never as rejected")
                .isEqualTo("ACCEPTED ACCEPTED true");
        assertThat(withdrawal.get().id()).as("the withdrawal did not touch the suggestion being accepted")
                .isNotEqualTo(create.id());
        assertThat(withdrawal.get().status()).as("it stands as a suggestion of its own")
                .isIn(SuggestionStatus.OPEN, SuggestionStatus.STALE);
    }

    @Test
    @DisplayName("an agent's withdrawal that came first is never written by a later accept")
    void aWithdrawalBeforeTheAcceptIsNeverWritten() {
        final Suggestion create = this.suggestObject("objects.create", null,
                "\"object\":{\"name\":\"Well\",\"x\":10,\"y\":10}");
        this.suggestObject("objects.delete", "{\"name\":\"Well\",\"x\":10,\"y\":10}", "");

        final AcceptResult result = this.suggestions.accept(Actor.of(this.mira), create.id());

        assertThat(result.outcome()).isNotEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.status(create.id())).isEqualTo("REJECTED");
        assertThat(this.pin(WELL)).isNull();
    }

    @Test
    @DisplayName("an accept that has begun wins over the agent's replacement: written, answered, and kept as accepted")
    void acceptBeatsAReplacementDuringTheWrite() {
        final String before = this.title();
        final Suggestion first = this.suggestTitle(before, "First");
        final AtomicReference<Suggestion> second = new AtomicReference<>();
        BEFORE_WRITE.set(() -> second.set(this.suggestTitle(before, "Second")));

        final AcceptResult result = this.suggestions.accept(Actor.of(this.mira), first.id());

        assertThat(result.outcome()).isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.title()).isEqualTo("First");
        assertThat(this.status(first.id())).isEqualTo("ACCEPTED");
        assertThat(this.jdbc.queryForObject("select decided_by from suggestion where id = ?", UUID.class, first.id()))
                .isEqualTo(this.mira.id());
        assertThat(second.get().id()).isNotEqualTo(first.id());
        assertThat(this.status(second.get().id())).as("the replacement stands on its own; its base no longer holds")
                .isIn("OPEN", "STALE");
    }

    @Test
    @DisplayName("an agent's object update that does not name a changed field in its base is refused")
    void agentsObjectUpdateNamesEveryChangedField() {
        this.personObject(this.mira, "objects.create", "\"object\":{\"name\":\"Well\",\"x\":10,\"y\":10}");
        this.personObject(this.mira, "objects.update", "\"changes\":{\"name\":\"Mira's well\"},\"base\":"
                + "{\"name\":\"Well\"}");
        final Actor bot = new Actor(this.olga, this.bold.withCall(UUID.randomUUID()));

        final LiveSubmitResult partial = this.live.submit(bot, this.canvas, List.of(new SubmittedOp("objects.update",
                MAPPER.readTree("{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + WELL + "\","
                        + "\"changes\":{\"name\":\"Bot well\"},\"base\":{\"x\":10}}"))));
        final LiveSubmitResult move = this.live.submit(bot, this.canvas, List.of(new SubmittedOp("objects.move",
                MAPPER.readTree("{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + WELL + "\","
                        + "\"x\":20,\"y\":20,\"base\":{\"x\":10}}"))));

        assertThat(partial.outcomes().getFirst().applied()).isFalse();
        assertThat(partial.outcomes().getFirst().reason()).isEqualTo("invalid");
        assertThat(move.outcomes().getFirst().applied()).isFalse();
        assertThat(Objects.requireNonNull(this.pin(WELL)).path("name").asString()).isEqualTo("Mira's well");
        assertThat(Objects.requireNonNull(this.pin(WELL)).path("x").asInt()).isEqualTo(10);

        final LiveSubmitResult full = this.live.submit(bot, this.canvas, List.of(new SubmittedOp("objects.update",
                MAPPER.readTree("{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + WELL + "\","
                        + "\"changes\":{\"name\":\"Bot well\"},\"base\":{\"name\":\"Mira's well\"}}"))));
        assertThat(full.outcomes().getFirst().applied()).as("a base that names the field is applied").isTrue();
    }

    @Test
    @DisplayName("a person's live update keeps working with a partial base")
    void peoplesUpdatesAreUnchanged() {
        this.personObject(this.mira, "objects.create", "\"object\":{\"name\":\"Well\",\"x\":10,\"y\":10}");
        this.personObject(this.mira, "objects.update", "\"changes\":{\"name\":\"Mira's well\"},\"base\":{}");
        assertThat(Objects.requireNonNull(this.pin(WELL)).path("name").asString()).isEqualTo("Mira's well");
    }

    @Test
    @DisplayName("an object suggestion that does not name a changed field in its base is refused when proposed")
    void objectSuggestionNamesEveryChangedField() {
        this.personObject(this.mira, "objects.create", "\"object\":{\"name\":\"Well\",\"x\":10,\"y\":10}");
        assertThatThrownBy(() -> this.suggestObject("objects.update", "{\"x\":10}",
                "\"changes\":{\"name\":\"Bot well\"}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
        assertThatThrownBy(() -> this.suggestObject("objects.move", "{\"x\":10}", "\"x\":20,\"y\":20"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("an agent withdrawing its own suggestion is recorded as withdrawn, not as its person's rejection")
    void withdrawalIsTheAgents() {
        final Suggestion first = this.suggestTitle(this.title(), "First");

        final Suggestion withdrawn = this.suggestions.reject(new Actor(this.olga,
                this.agent.withCall(UUID.randomUUID())), first.id());

        assertThat(withdrawn.status()).isEqualTo(SuggestionStatus.REJECTED);
        assertThat(withdrawn.decidedBy()).isNull();
        assertThat(withdrawn.withdrawn()).isTrue();
        final Map<String, Object> row = this.jdbc.queryForMap("select decided_by, withdrawn from suggestion where "
                + "id = ?", first.id());
        assertThat(row.get("decided_by")).isNull();
        assertThat(row.get("withdrawn")).isEqualTo(true);

        final Suggestion other = this.suggestTitle(this.title(), "Other");
        assertThat(this.suggestions.reject(Actor.of(this.olga), other.id()).withdrawn())
                .as("the person's own rejection stays a rejection").isFalse();
    }

    @Test
    @DisplayName("the history names who suggested an accepted value and who accepted it")
    void historyNamesSuggesterAndAccepter() {
        final Suggestion suggestion = this.suggestTitle(this.title(), "Accepted title");
        assertThat(this.suggestions.accept(Actor.of(this.mira), suggestion.id()).outcome())
                .isEqualTo(AcceptOutcome.ACCEPTED);

        final HistoryViews.Revision newest = this.newestTitle();

        assertThat(Objects.requireNonNull(newest.user()).agent()).isNotNull();
        final HistoryViews.Suggested suggested = Objects.requireNonNull(newest.suggestion(), "suggestion");
        assertThat(suggested.id()).isEqualTo(suggestion.id());
        assertThat(Objects.requireNonNull(suggested.agent()).name()).isEqualTo(this.agent.name());
        assertThat(Objects.requireNonNull(suggested.agent()).personId()).isEqualTo(this.olga.id());
        assertThat(Objects.requireNonNull(suggested.acceptedBy()).username()).isEqualTo(this.mira.username());
    }

    @Test
    @DisplayName("the history of a taken-over suggestion names the agent that suggested it and who took it over")
    void historyOfATakeOver() {
        final Suggestion suggestion = this.suggestTitle(this.title(), "Taken over");
        this.connections.revokeNow(this.agent.connectionId());
        assertThat(this.suggestions.accept(Actor.of(this.mira), suggestion.id()).outcome())
                .isEqualTo(AcceptOutcome.ACCEPTED);

        final HistoryViews.Revision newest = this.newestTitle();

        assertThat(Objects.requireNonNull(newest.user()).username()).isEqualTo(this.mira.username());
        assertThat(newest.user().agent()).as("the accepting person wrote it in their own name").isNull();
        final HistoryViews.Suggested suggested = Objects.requireNonNull(newest.suggestion(), "suggestion");
        assertThat(Objects.requireNonNull(suggested.agent()).name()).isEqualTo(this.agent.name());
        assertThat(Objects.requireNonNull(suggested.agent()).personId()).isEqualTo(this.olga.id());
        assertThat(Objects.requireNonNull(suggested.acceptedBy()).username()).isEqualTo(this.mira.username());
    }

    @Test
    @DisplayName("the stroke of an accepted object suggestion names who suggested and who accepted it")
    void strokeNamesSuggesterAndAccepter() {
        final Suggestion create = this.suggestObject("objects.create", null,
                "\"object\":{\"name\":\"Well\",\"x\":10,\"y\":10}");
        assertThat(this.suggestions.accept(Actor.of(this.mira), create.id()).outcome())
                .isEqualTo(AcceptOutcome.ACCEPTED);

        final HistoryViews.Stroke newest = this.history.strokes(this.project, this.canvas, null, null, 1, this.olga)
                .getFirst();

        final HistoryViews.Suggested suggested = Objects.requireNonNull(newest.suggestion(), "suggestion");
        assertThat(suggested.id()).isEqualTo(create.id());
        assertThat(Objects.requireNonNull(suggested.acceptedBy()).username()).isEqualTo(this.mira.username());
    }

    @Test
    @DisplayName("a value outside the head of a document stored in parts is refused without naming a writer")
    void outsideTheHeadNamesNoWriter() {
        final Actor bot = new Actor(this.olga, this.bold.withCall(UUID.randomUUID()));
        final PatchResult result = this.patches.apply(bot, List.of(new PathEdit(this.canvas,
                DocumentPath.parse("/pins"), null, NODES.stringNode("x"))));

        assertThat(result.applied()).isFalse();
        final LeafOutcome leaf = result.leaves().getFirst();
        assertThat(leaf.kind()).isEqualTo(LeafKind.REFUSED);
        assertThat(leaf.refusal()).isEqualTo(LeafRefusal.NOT_WRITABLE_HERE);
        assertThat(leaf.by()).isNull();
    }

    /**
     * Reads the newest change of the sheet's title, as Olga sees it.
     *
     * @return the change
     */
    @NotNull
    private HistoryViews.Revision newestTitle() {
        return this.history.revisions(this.project, this.sheet, "/title", null, 1, null, null, null, this.olga)
                .getFirst();
    }

    /**
     * Reads a suggestion's stored status.
     *
     * @param id the suggestion
     * @return the status column
     */
    @NotNull
    private String status(@NotNull final UUID id) {
        return Objects.requireNonNull(this.jdbc.queryForObject("select status from suggestion where id = ?",
                String.class, id));
    }

    /**
     * Has the suggesting agent propose a new title.
     *
     * @param base     the title it read
     * @param proposed the title it proposes
     * @return the stored suggestion
     */
    @NotNull
    private Suggestion suggestTitle(@NotNull final String base, @NotNull final String proposed) {
        return this.suggestions.propose(new Actor(this.olga, this.agent.withCall(UUID.randomUUID())),
                new SuggestionDraft(this.project, this.sheet, SuggestionKind.PATH, NODES.objectNode().put("path",
                        "/title"), NODES.stringNode(base), NODES.stringNode(proposed), null));
    }

    /**
     * Has the suggesting agent propose an object operation on the well.
     *
     * @param kind the operation
     * @param base what it read of the well, as JSON, or {@code null}
     * @param rest the rest of the payload, without braces
     * @return the stored suggestion
     */
    @NotNull
    private Suggestion suggestObject(@NotNull final String kind, @Nullable final String base,
                                     @NotNull final String rest) {
        final ObjectNode proposed = NODES.objectNode().put("kind", kind);
        proposed.set("data", MAPPER.readTree("{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + WELL + "\""
                + (rest.isEmpty() ? "" : "," + rest) + "}"));
        return this.suggestions.propose(new Actor(this.olga, this.agent.withCall(UUID.randomUUID())),
                new SuggestionDraft(this.project, this.canvas, SuggestionKind.OBJECT, NODES.objectNode().put("part",
                        "pins").put("layer", "markers").put("id", WELL), base == null ? null : MAPPER.readTree(base),
                        proposed, null));
    }

    /**
     * Applies a person's live object operation on the well.
     *
     * @param person who
     * @param kind   the operation
     * @param rest   the rest of the payload, without braces
     */
    private void personObject(@NotNull final UserEntity person, @NotNull final String kind,
                              @NotNull final String rest) {
        this.ops.apply(new LiveOp(this.project, this.canvas, new LivePerson(person.id(), person.username(),
                person.displayName()), kind, MAPPER.readTree("{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                + WELL + "\"," + rest + "}")));
    }

    /**
     * Reads a pin of the canvas from its stored buckets.
     *
     * @param id the pin
     * @return the pin, or {@code null} if it is not stored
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
     * Creates a document of the fixture module.
     *
     * @param client      who creates it
     * @param projectPath the project's path
     * @param type        the type
     * @param name        the name
     * @return the document's id
     */
    @NotNull
    private static UUID create(@NotNull final HttpTestClient client, @NotNull final String projectPath,
                               @NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = client.send("POST", projectPath + "/documents", HttpTestClient.json(
                Map.of("module", ContributorFixture.ID, "type", type, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.location().substring(created.location().lastIndexOf('/') + 1));
    }

    /**
     * Wires a suggestion writer that runs a hook once before it writes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Hooked {

        /**
         * Creates the configuration.
         */
        Hooked() {
        }

        /**
         * Returns the hooked writer.
         *
         * @param patches      the patches
         * @param live         the live channel
         * @param parts        the part operations
         * @param documents    the documents
         * @param rows         the document rows
         * @param held         the documents others are built on
         * @param strokes      the strokes
         * @param events       the events
         * @param transactions the transactions
         * @param clock        the clock
         * @return the writer
         */
        @NotNull
        @Bean
        @Primary
        SuggestionWriter hookedWriter(@NotNull final DocumentPatches patches,
                                      @NotNull final ObjectProvider<AgentLive> live,
                                      @NotNull final ObjectProvider<PartOps> parts,
                                      @NotNull final DocumentService documents,
                                      @NotNull final DocumentRepository rows,
                                      @NotNull final HeldDocuments held,
                                      @NotNull final StrokeJournal strokes,
                                      @NotNull final ApplicationEventPublisher events,
                                      @NotNull final PlatformTransactionManager transactions,
                                      @NotNull final Clock clock) {
            return new HookedWriter(patches, live, parts, documents, rows, held, strokes, events, transactions, clock);
        }
    }

    /**
     * A suggestion writer that runs a hook once before it writes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class HookedWriter extends SuggestionWriter {

        /**
         * Creates the writer.
         *
         * @param patches      the patches
         * @param live         the live channel
         * @param parts        the part operations
         * @param documents    the documents
         * @param rows         the document rows
         * @param held         the documents others are built on
         * @param strokes      the strokes
         * @param events       the events
         * @param transactions the transactions
         * @param clock        the clock
         */
        HookedWriter(@NotNull final DocumentPatches patches,
                     @NotNull final ObjectProvider<AgentLive> live,
                     @NotNull final ObjectProvider<PartOps> parts,
                     @NotNull final DocumentService documents,
                     @NotNull final DocumentRepository rows,
                     @NotNull final HeldDocuments held,
                     @NotNull final StrokeJournal strokes,
                     @NotNull final ApplicationEventPublisher events,
                     @NotNull final PlatformTransactionManager transactions,
                     @NotNull final Clock clock) {
            super(patches, live, parts, documents, rows, held, strokes, events, transactions, clock);
        }

        /**
         * Runs the hook once, then writes.
         *
         * @param suggestion the suggestion
         * @param writer     the writer
         * @return what was written
         */
        @NotNull
        @Override
        public Written write(@NotNull final Suggestion suggestion, @NotNull final Actor writer) {
            final Runnable hook = BEFORE_WRITE.getAndSet(null);
            if (hook != null) {
                hook.run();
            }
            return super.write(suggestion, writer);
        }
    }
}
