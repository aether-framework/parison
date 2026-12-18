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

package de.splatgames.parison.server.content.document.write;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.EditSources;
import de.splatgames.parison.server.content.document.guard.WriteRefused;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.write.ledger.LedgerModule;
import de.splatgames.parison.server.content.history.dto.HistoryViews;
import de.splatgames.parison.server.content.history.revert.AgentReverts;
import de.splatgames.parison.server.content.history.revert.RevertPreview;
import de.splatgames.parison.server.content.history.revert.RevertScope;
import de.splatgames.parison.server.content.history.revert.RevertWindow;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.HistoryService;
import de.splatgames.parison.server.content.suggestion.service.AcceptOutcome;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.modules.agent.ActiveDefinitions;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.activity.dto.ActivityViews;
import de.splatgames.parison.server.workspace.activity.service.ProjectVisits;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * Checks a document type's write rules on every write path of the server, with a ledger whose rows belong to people.
 *
 * <p>Kira owns the project. Lena is an editor who may read the ledger but not change it, sees the person Ada but not
 * the person Sam, who sits in a folder only Kira sees. The invariants: Lena never reads Sam's row, by any surface;
 * no write of hers loses it; a refused write changes nothing; she changes Ada's text, and nothing else, by delegation;
 * and only the module itself removes a person's row.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class OwnedRowsWriteTest {

    /**
     * The directory with the ledger module's jar.
     */
    @NotNull
    private static final Path MODULES = build("ledger-modules");

    /**
     * The ledger module's definition.
     */
    @NotNull
    private static final ModuleDefinition LEDGER = ModuleDefinition.of(new LedgerModule());

    /**
     * Reads stored content.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The text of Sam's row, which Lena must never read.
     */
    @NotNull
    private static final String SECRET = "sam-secret-text";

    /**
     * The server's port.
     */
    @LocalServerPort
    int port;

    /**
     * Finds the people.
     */
    @Autowired
    UserRepository users;

    /**
     * The document service.
     */
    @Autowired
    DocumentService documents;

    /**
     * Opens calls to module code.
     */
    @Autowired
    ModuleCalls calls;

    /**
     * Computes effective access.
     */
    @Autowired
    Permissions permissions;

    /**
     * The definitions of the loaded modules.
     */
    @Autowired
    ActiveDefinitions definitions;

    /**
     * The stored documents.
     */
    @Autowired
    DocumentRepository rows;

    /**
     * Applies value edits.
     */
    @Autowired
    DocumentPatches patches;

    /**
     * Reads the history.
     */
    @Autowired
    HistoryService history;

    /**
     * Keeps and lists the suggestions.
     */
    @Autowired
    Suggestions suggestions;

    /**
     * Connects agents.
     */
    @Autowired
    AgentConnections connections;

    /**
     * Runs tools as the endpoint does.
     */
    @Autowired
    ToolDispatcher dispatcher;

    /**
     * Writes settings.
     */
    @Autowired
    JdbcClient jdbc;

    /**
     * Plans the undo of an agent's work.
     */
    @Autowired
    AgentReverts reverts;

    /**
     * Counts what changed since a visit.
     */
    @Autowired
    ProjectVisits visits;

    /**
     * Kira's browser.
     */
    private HttpTestClient kiraBrowser;

    /**
     * Lena's browser.
     */
    private HttpTestClient lenaBrowser;

    /**
     * The run's suffix.
     */
    private String run;

    /**
     * The project path.
     */
    private String project;

    /**
     * The project id.
     */
    private UUID projectId;

    /**
     * The person Lena sees and may change.
     */
    private UUID ada;

    /**
     * The person only Kira sees.
     */
    private UUID sam;

    /**
     * The ledger, in a folder only Kira may change.
     */
    private UUID ledger;

    /**
     * Creates the test.
     */
    OwnedRowsWriteTest() {
        // The fields are set by Spring and by start().
    }

    /**
     * Points the server at the ledger module.
     *
     * @param registry the properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Sets the project up: the people, the folders, the ledger with Ada's, Sam's and an unowned row.
     */
    @BeforeEach
    void start() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.kiraBrowser = admin.createUser(this.port, "kira" + this.run);
        this.project = this.kiraBrowser.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Ledger " + this.run))).location();
        this.projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        assertThat(this.kiraBrowser.send("PUT", this.project + "/modules/" + LedgerModule.ID.value(), null).status())
                .isEqualTo(200);
        this.lenaBrowser = admin.createUser(this.port, "lena" + this.run);
        assertThat(this.kiraBrowser.send("PUT", this.project + "/members/lena" + this.run,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final UUID secret = this.folder("Secret");
        final UUID locked = this.folder("Locked");
        this.restrict(secret, List.of("kira" + this.run), null);
        this.restrict(locked, null, List.of("kira" + this.run));
        this.ada = this.create(null, LedgerModule.PEOPLE.name(), "Ada", person("Ada"));
        this.sam = this.create(secret, LedgerModule.PEOPLE.name(), "Sam", person("Sam"));
        this.ledger = this.create(locked, LedgerModule.LEDGERS.name(), "Ledger", ledger(new LedgerModule.Ledger(
                List.of(row("a", this.ada, "ada text"), row("s", this.sam, SECRET), row("x", null, "plain")))));
    }

    /**
     * Every read surface leaves Sam's row out for Lena and shows it to Kira: the service, the REST content, the
     * history of changes, the last change of each place, an agent's read and search, and the project export.
     * Suggestions, visit counts, progress and the undo of an agent's work have tests of their own.
     */
    @Test
    void noSurfaceShowsAHiddenRow() {
        this.replaceAs(this.kira(), this.storedLedger().rows().stream().map(each -> each.id().equals("s")
                ? new LedgerModule.Row("s", each.owner(), SECRET + " again") : each).toList());
        assertThat(ids(this.readAs(this.lena()))).containsExactly("a", "x");
        assertThat(ids(this.readAs(this.kira()))).containsExactly("a", "s", "x");
        final HttpTestClient.Answer rest = this.lenaBrowser.send("GET", this.project + "/documents/" + this.ledger,
                null);
        assertThat(rest.status()).as(rest.body()).isEqualTo(200);
        assertThat(rest.body()).doesNotContain(SECRET).doesNotContain(this.sam.toString());
        assertThat(this.kiraBrowser.send("GET", this.project + "/documents/" + this.ledger, null).body())
                .contains(SECRET);
        final List<HistoryViews.Revision> lenas = this.history.revisions(this.projectId, this.ledger, null, null, null,
                null, null, null, null, this.lena());
        assertThat(lenas.toString()).doesNotContain(SECRET);
        assertThat(this.history.revisions(this.projectId, this.ledger, null, null, null, null, null, null, null,
                this.kira()).toString()).contains(SECRET);
        assertThat(this.history.latest(this.projectId, this.ledger, null, this.lena()).keySet())
                .noneMatch(path -> path.contains("{s}"));

        final Actor lenaAgent = this.agent(this.lena());
        final Actor kiraAgent = this.agent(this.kira());
        final ObjectNode read = JSON.createObjectNode().put("document", this.ledger.toString());
        assertThat(this.answer("document_read", lenaAgent, read).toString()).doesNotContain(SECRET)
                .doesNotContain(this.sam.toString());
        assertThat(this.answer("document_read", kiraAgent, read).toString()).contains(SECRET);
        final ObjectNode search = JSON.createObjectNode().put("query", SECRET);
        assertThat(this.answer("search", lenaAgent, search).path("results")).isEmpty();
        assertThat(this.answer("search", kiraAgent, search).path("results")).isNotEmpty();

        assertThat(this.exported(this.lenaBrowser)).doesNotContain(SECRET).doesNotContain(this.sam.toString());
        assertThat(this.exported(this.kiraBrowser)).contains(SECRET);
    }

    /**
     * Exports the project as a person and returns the text of every file in the archive.
     *
     * @param who the person's browser
     * @return the files' text, one after another
     */
    @NotNull
    private String exported(@NotNull final HttpTestClient who) {
        final HttpTestClient.Download download = who.download("POST", this.project + "/export", null);
        assertThat(download.status()).isEqualTo(200);
        final StringBuilder text = new StringBuilder();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(download.body()),
                StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                text.append(entry.getName()).append('\n')
                        .append(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).append('\n');
            }
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return text.toString();
    }

    /**
     * What changed since Lena's last visit counts no change of a row she does not see: Kira's change of Sam's row
     * alone shows Lena no change of the ledger, and beside a change of the unowned row it counts that one only.
     */
    @Test
    void visitCountsLeaveHiddenRowsOut() {
        final Instant since = Instant.now();
        this.replaceAs(this.kira(), this.storedLedger().rows().stream().map(each -> each.id().equals("s")
                ? new LedgerModule.Row("s", each.owner(), SECRET + " changed") : each).toList());
        assertThat(this.ledgerChanges(since)).isEmpty();
        this.replaceAs(this.kira(), this.storedLedger().rows().stream().map(each -> each.id().equals("x")
                ? new LedgerModule.Row("x", each.owner(), "plain changed") : each).toList());
        assertThat(this.ledgerChanges(since)).singleElement()
                .satisfies(entry -> assertThat(entry.changes()).isEqualTo(1));
    }

    /**
     * Returns what Lena is told changed in the ledger since a time.
     *
     * @param since the time
     * @return the entries of the ledger
     */
    @NotNull
    private List<ActivityViews.DocumentChanges> ledgerChanges(@NotNull final Instant since) {
        return this.visits.changes(this.projectId, since, this.lena()).entries().stream()
                .filter(entry -> entry.documentId().equals(this.ledger)).toList();
    }

    /**
     * The progress of the ledger counts for Lena only the rows she sees, wherever it is shown to her: when she reads
     * it, in the list of the project's documents and when documents are measured for her. Kira's counts take every
     * row.
     */
    @Test
    void progressCountsOnlyTheRowsTheReaderSees() {
        final List<LedgerModule.Row> seen = this.readAs(this.lena()).rows();
        assertThat(seen).noneMatch(each -> each.id().equals("s"));
        assertThat(this.writtenTotal(this.documents.read(this.projectId, this.ledger, this.kira()).document()))
                .isEqualTo(this.storedLedger().rows().size());
        assertThat(this.writtenTotal(this.documents.read(this.projectId, this.ledger, this.lena()).document()))
                .isEqualTo(seen.size());
        assertThat(this.documents.list(this.projectId, this.lena()).stream()
                .filter(each -> each.id().equals(this.ledger)).map(this::writtenTotal)).containsExactly(seen.size());
        assertThat(this.documents.measuredFor(List.of(this.rows.findById(this.ledger).orElseThrow()), this.lena())
                .stream().map(this::writtenTotal)).containsExactly(seen.size());
        assertThat(this.writtenTotal(this.rows.findById(this.ledger).orElseThrow()))
                .as("nothing measured for Lena is stored").isEqualTo(this.storedLedger().rows().size());
    }

    /**
     * Returns the total of the ledger's progress facet as a document carries it.
     *
     * @param document the ledger
     * @return the number of rows the facet counts
     */
    private int writtenTotal(@NotNull final DocumentEntity document) {
        final String progress = Objects.requireNonNull(document.progress(), "progress");
        final JsonNode facets = JsonMapper.builder().build().readTree(progress);
        return facets.get(0).get("total").asInt();
    }

    /**
     * Module code an agent calls reads the rows the agent may see, not those its person sees: Kira sees every row,
     * but her agent reaches only ledgers, not the people who own rows, so through its module call the ledger holds
     * only the unowned row. The call reads with the types of the loaded module, as the module's own code does.
     */
    @Test
    void anAgentsModuleCallReadsRowsByTheAgentsReach() {
        AgentSignIn.agents(this.jdbc, true, false);
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(this.projectId.toString(),
                Optional.empty(), Optional.empty(), Map.of(LedgerModule.ID.value(), new ModuleGrant(
                List.of(LedgerModule.LEDGERS.name()), List.of(Action.READ), Map.of(), false)), false)));
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(this.kira().id(),
                "test-client", "Claude", "claude.ai", "Claude", false, AgentMode.ACCEPT_ALL, grant));
        final Actor agent = new Actor(this.kira(), new AgentRef(connection.id(), "Claude", false, "test-client",
                null));
        final Actor kira = Actor.of(this.kira());
        try (ModuleCall call = this.calls.open(this.permissions.of(this.projectId, agent), agent, this.projectId,
                LedgerModule.ID)) {
            assertThat(this.rowsRead(call, LedgerModule.LEDGERS.name())).containsExactly(List.of("x"));
            assertThat(this.rowsRead(call, LedgerModule.PEOPLE.name())).isEmpty();
        }
        try (ModuleCall call = this.calls.open(this.permissions.of(this.projectId, kira), kira, this.projectId,
                LedgerModule.ID)) {
            assertThat(this.rowsRead(call, LedgerModule.LEDGERS.name())).containsExactly(List.of("a", "s", "x"));
        }
    }

    /**
     * Reads the documents of one type of the loaded ledger module through a module call.
     *
     * @param call the call
     * @param type the type's name
     * @return per document read, the ids of its rows; for people, an empty list each
     */
    @NotNull
    private List<List<String>> rowsRead(@NotNull final ModuleCall call, @NotNull final String type) {
        final DocumentDefinition<?> loaded = this.definitions.find(LedgerModule.ID).orElseThrow().documents()
                .stream().filter(definition -> definition.type().name().equals(type)).findFirst().orElseThrow();
        return encoded(call, loaded).stream().map(content -> content.has("rows") ? ids(decode(content))
                : List.<String>of()).toList();
    }

    /**
     * Reads the documents of a loaded type through a module call, encoded back to JSON.
     *
     * @param <T>        the content type in the module's own class loader
     * @param call       the call
     * @param definition the loaded type's definition
     * @return the contents
     */
    @NotNull
    private static <T> List<JsonNode> encoded(@NotNull final ModuleCall call,
                                              @NotNull final DocumentDefinition<T> definition) {
        return call.documents().documents(definition.type()).stream().map(document -> definition.codec()
                .encodeStart(JsonNodeOps.INSTANCE, document.content()).getOrThrow(IllegalStateException::new))
                .toList();
    }

    /**
     * The undo of an agent's work shows nothing of a row the person no longer sees: in a ledger outside the locked
     * folder, Lena's agent changes Ada's row, which the undo then offers; once the row is given to Sam, the undo
     * neither offers nor names it.
     */
    @Test
    void anUndoShowsNoRowThePersonNoLongerSees() {
        this.ledger = this.openLedger();
        final Actor agent = this.agent(this.lena());
        final PatchResult applied = this.patches.apply(agent, List.of(new PathEdit(this.ledger, textOf("a"),
                StringNode.valueOf("ada text"), StringNode.valueOf("ada by the agent"))));
        assertThat(applied.applied()).as(applied.toString()).isTrue();
        final RevertScope scope = new RevertScope(Objects.requireNonNull(agent.agent()).connectionId(),
                RevertWindow.TODAY, null);
        assertThat(this.reverts.preview(Actor.of(this.lena()), scope).documents())
                .anyMatch(each -> each.documentId().equals(this.ledger) && each.undone() > 0);

        this.giveAsModule(this.storedLedger().rows().stream().map(each -> each.id().equals("a")
                ? new LedgerModule.Row("a", this.sam.toString(), each.text()) : each).toList());
        final RevertPreview preview = this.reverts.preview(Actor.of(this.lena()), scope);
        assertThat(preview.documents()).noneMatch(each -> each.documentId().equals(this.ledger));
    }

    /**
     * Creates a ledger at the top of the project, which Lena may change, with the rows of the locked one.
     *
     * @return the new ledger's id
     */
    @NotNull
    private UUID openLedger() {
        return this.create(null, LedgerModule.LEDGERS.name(), "Open ledger", ledger(new LedgerModule.Ledger(
                List.of(row("a", this.ada, "ada text"), row("s", this.sam, SECRET), row("x", null, "plain")))));
    }

    /**
     * Replaces the ledger's rows as the ledger module, which may give a row to another owner, on Kira's behalf.
     *
     * @param rowsOf the rows
     */
    private void giveAsModule(@NotNull final List<LedgerModule.Row> rowsOf) {
        EditSources.call(EditSource.of(LedgerModule.ID), () -> this.documents.replace(this.projectId, this.ledger,
                ledger(new LedgerModule.Ledger(rowsOf)), 1, this.version(), ContentChangeKind.EDIT, false, null, null,
                this.kira()));
    }

    /**
     * The history pages over the changes Lena sees: after a change of Ada's row come many changes of rows she does
     * not see, and every page but the last is full, the last reaches Ada's change, and none shows a hidden row. A
     * hidden change as the cursor is answered like a change that does not exist.
     */
    @Test
    void historyPagesOverTheChangesTheReaderSees() {
        this.replaceAs(this.lena(), this.readAs(this.lena()).rows().stream().map(each -> each.id().equals("a")
                ? new LedgerModule.Row("a", each.owner(), "ada by lena") : each).toList());
        final List<LedgerModule.Row> many = new ArrayList<>(this.storedLedger().rows());
        for (int index = 0; index < 60; index++) {
            many.add(row("h" + index, this.sam, "hidden " + index));
        }
        this.replaceAs(this.kira(), many);
        final int limit = 5;
        final List<HistoryViews.Revision> seen = new ArrayList<>();
        UUID before = null;
        for (int page = 0; page < 50; page++) {
            final List<HistoryViews.Revision> revisions = this.history.revisions(this.projectId, this.ledger, null,
                    before, limit, null, null, null, null, this.lena());
            seen.addAll(revisions);
            if (revisions.size() < limit) {
                break;
            }
            before = revisions.getLast().id();
        }
        assertThat(seen).as("Lena reaches the change of Ada's row").anyMatch(each -> each.path().contains("{a}"));
        assertThat(seen).noneMatch(each -> each.path().contains("{h") || each.path().contains("{s}"));

        final UUID hidden = this.history.revisions(this.projectId, this.ledger, null, null, limit, null, null, null,
                null, this.kira()).stream().filter(each -> each.path().contains("{h")).findFirst().orElseThrow().id();
        final UUID unknown = UUID.randomUUID();
        final ApiException fromHidden = refusal(() -> this.history.revisions(this.projectId, this.ledger, null, hidden,
                limit, null, null, null, null, this.lena()));
        final ApiException fromUnknown = refusal(() -> this.history.revisions(this.projectId, this.ledger, null,
                unknown, limit, null, null, null, null, this.lena()));
        assertThat(fromHidden.status()).isEqualTo(fromUnknown.status());
        assertThat(fromHidden.getMessage().replace(hidden.toString(), "?"))
                .isEqualTo(fromUnknown.getMessage().replace(unknown.toString(), "?"));
    }

    /**
     * No suggestion on a row Lena does not see reaches her, by any surface that lists or finds suggestions: not a
     * change of Sam's text, not a new row for Sam, not a change that gives a row to Sam, not her own agent's
     * suggestion on a row that went to Sam after it was made. Kira sees them all; the suggestion on Ada's row stays
     * visible to Lena.
     */
    @Test
    void noSuggestionShowsAHiddenRow() {
        final Actor kiraAgent = this.agent(this.kira());
        final Actor lenaAgent = this.agent(this.lena());
        final Suggestion samText = this.suggestions.propose(kiraAgent, this.draft("/rows/{s}/text",
                StringNode.valueOf(SECRET), StringNode.valueOf(SECRET + " suggested")));
        final Suggestion samRow = this.suggestions.propose(kiraAgent, this.draft("/rows/{n}", null,
                JSON.valueToTree(row("n", this.sam, SECRET + " new row"))));
        final Suggestion adaText = this.suggestions.propose(kiraAgent, this.draft("/rows/{a}/text",
                StringNode.valueOf("ada text"), StringNode.valueOf("ada suggested")));
        final Suggestion toSam = this.suggestions.propose(kiraAgent, this.draft("/rows/{x}/owner",
                StringNode.valueOf(""), StringNode.valueOf(this.sam.toString())));
        final Suggestion lenas = this.suggestions.propose(lenaAgent, this.draft("/rows/{x}/text",
                StringNode.valueOf("plain"), StringNode.valueOf(SECRET + " by lena's agent")));
        assertThat(this.suggestions.open(Actor.of(this.kira()), this.projectId, this.ledger))
                .extracting(Suggestion::id).contains(samText.id(), samRow.id(), adaText.id(),
                        toSam.id(), lenas.id());
        assertThat(this.answer("suggestions_read", lenaAgent).toString()).contains(SECRET + " by lena's agent");

        // The unowned row goes to Sam: from now on Lena sees neither the row nor any suggestion on it.
        this.replaceAs(this.kira(), this.storedLedger().rows().stream().map(each -> each.id().equals("x")
                ? new LedgerModule.Row("x", this.sam.toString(), each.text()) : each).toList());

        final List<UUID> hidden = List.of(samText.id(), samRow.id(), toSam.id(), lenas.id());
        assertThat(this.suggestions.open(Actor.of(this.lena()), this.projectId, this.ledger))
                .extracting(Suggestion::id).contains(adaText.id());
        assertThat(this.suggestions.open(Actor.of(this.lena()), this.projectId, this.ledger))
                .extracting(Suggestion::id).doesNotContainAnyElementsOf(hidden);
        assertThat(this.suggestions.open(Actor.of(this.lena()), this.projectId, null))
                .extracting(Suggestion::id).doesNotContainAnyElementsOf(hidden);
        for (final UUID id : hidden) {
            assertThat(this.suggestions.find(Actor.of(this.lena()), id)).as(id.toString()).isEmpty();
            assertThat(this.suggestions.find(Actor.of(this.kira()), id)).as(id.toString()).isPresent();
        }
        for (final String path : List.of("/documents/" + this.ledger + "/suggestions", "/suggestions")) {
            final HttpTestClient.Answer listed = this.lenaBrowser.send("GET", this.project + path, null);
            assertThat(listed.status()).as(listed.body()).isEqualTo(200);
            assertThat(listed.body()).as(path).doesNotContain(SECRET).doesNotContain(this.sam.toString());
            assertThat(this.kiraBrowser.send("GET", this.project + path, null).body()).as(path).contains(SECRET);
        }
        assertThat(this.answer("suggestions_read", lenaAgent).toString()).doesNotContain(SECRET)
                .doesNotContain(this.sam.toString());
        assertThat(this.answer("suggestions_read", kiraAgent).toString()).contains(SECRET);
    }

    /**
     * A suggestion on a row Lena does not see stays open when she looks: her lists, her agent's read and the
     * listing of the browser never judge it by the content she sees, in which Sam's row is missing, so Kira finds
     * every one of them still open, and still fitting, afterwards.
     */
    @Test
    void aReaderWhoMissesTheRowLeavesItsSuggestionOpen() {
        final Actor kiraAgent = this.agent(this.kira());
        final Suggestion samText = this.suggestions.propose(kiraAgent, this.draft("/rows/{s}/text",
                StringNode.valueOf(SECRET), StringNode.valueOf(SECRET + " suggested")));
        final Suggestion adaText = this.suggestions.propose(kiraAgent, this.draft("/rows/{a}/text",
                StringNode.valueOf("ada text"), StringNode.valueOf("ada suggested")));

        this.suggestions.open(Actor.of(this.lena()), this.projectId, this.ledger);
        this.suggestions.open(Actor.of(this.lena()), this.projectId, null);
        this.suggestions.find(Actor.of(this.lena()), samText.id());
        for (final String path : List.of("/documents/" + this.ledger + "/suggestions", "/suggestions")) {
            assertThat(this.lenaBrowser.send("GET", this.project + path, null).status()).as(path).isEqualTo(200);
        }
        this.answer("suggestions_read", this.agent(this.lena()));

        for (final Suggestion suggestion : List.of(samText, adaText)) {
            assertThat(this.suggestions.find(Actor.of(this.kira()), suggestion.id()).orElseThrow().status())
                    .as("the suggestion on %s after Lena looked", suggestion.target()).isEqualTo(SuggestionStatus.OPEN);
        }
        assertThat(this.suggestions.open(Actor.of(this.kira()), this.projectId, this.ledger))
                .extracting(Suggestion::id).contains(samText.id(), adaText.id());
    }

    /**
     * Lena may not change the ledger, but she changes Ada's text: every changed value lies in Ada's row; Sam's row
     * stays as stored though she never sent it.
     */
    @Test
    void aWriterChangesTheRowsOfPeopleTheyMayChange() {
        final LedgerModule.Ledger seen = this.readAs(this.lena());
        this.replaceAs(this.lena(), seen.rows().stream().map(each -> each.id().equals("a")
                ? new LedgerModule.Row("a", each.owner(), "ada by lena") : each).toList());
        final LedgerModule.Ledger stored = this.storedLedger();
        assertThat(stored.rows()).containsExactly(row("a", this.ada, "ada by lena"), row("s", this.sam, SECRET),
                row("x", null, "plain"));
    }

    /**
     * A delegated write that changes anything outside a row Lena may change is refused, and nothing is stored; one
     * that changes no row she may change at all gets the refusal of her own access to the ledger.
     */
    @Test
    void aDelegatedWriteBeyondItsRowsChangesNothing() {
        final JsonNode before = this.storedJson();
        final LedgerModule.Ledger seen = this.readAs(this.lena());
        assertThatThrownBy(() -> this.replaceAs(this.lena(), seen.rows().stream()
                .map(each -> new LedgerModule.Row(each.id(), each.owner(), each.text() + "!")).toList()))
                .isInstanceOf(WriteRefused.class);
        assertThat(this.storedJson()).isEqualTo(before);
        final List<LedgerModule.Row> added = new ArrayList<>(seen.rows());
        added.add(row("n", null, "new"));
        assertThatThrownBy(() -> this.replaceAs(this.lena(), added)).isInstanceOfSatisfying(ApiException.class,
                refused -> assertThat(refused.status()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(this.storedJson()).isEqualTo(before);
    }

    /**
     * A delegated writer changes values of the rows she may change and nothing else: moving rows, alone or with a
     * value she may change, and saving the ledger unchanged are refused with her own access to the ledger, and leave
     * its content and version as they were.
     */
    @Test
    void aDelegatedWriterNeitherMovesRowsNorSavesUnchanged() {
        final JsonNode before = this.storedJson();
        final long version = this.version();
        final List<LedgerModule.Row> seen = this.readAs(this.lena()).rows();
        final List<LedgerModule.Row> reversed = new ArrayList<>(seen);
        Collections.reverse(reversed);
        final List<LedgerModule.Row> movedAndChanged = reversed.stream().map(each -> each.id().equals("a")
                ? new LedgerModule.Row("a", each.owner(), "ada moved") : each).toList();
        for (final List<LedgerModule.Row> written : List.of(reversed, movedAndChanged, seen)) {
            assertThatThrownBy(() -> this.replaceAs(this.lena(), written)).as("%s", written)
                    .isInstanceOfSatisfying(ApiException.class,
                            refused -> assertThat(refused.status()).isEqualTo(HttpStatus.FORBIDDEN));
            assertThat(this.storedJson()).isEqualTo(before);
            assertThat(this.version()).isEqualTo(version);
        }
    }

    /**
     * Lena cannot reach Sam's row: a row she forges with its id is dropped, and the stored row stays. Alone, the
     * forged row leaves nothing to store, and the write is refused with her own access to the ledger; beside a change
     * of Ada's row, that change is stored and the forged row is still dropped.
     */
    @Test
    void aForgedHiddenRowIsIgnored() {
        final JsonNode before = this.storedJson();
        final List<LedgerModule.Row> forged = new ArrayList<>(this.readAs(this.lena()).rows());
        forged.add(row("s", this.ada, "forged"));
        assertThatThrownBy(() -> this.replaceAs(this.lena(), forged)).isInstanceOfSatisfying(ApiException.class,
                refused -> assertThat(refused.status()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(this.storedJson()).isEqualTo(before);
        forged.replaceAll(each -> each.id().equals("a") ? new LedgerModule.Row("a", each.owner(), "ada by lena")
                : each);
        this.replaceAs(this.lena(), forged);
        assertThat(this.storedLedger().rows()).containsExactly(row("a", this.ada, "ada by lena"),
                row("s", this.sam, SECRET), row("x", null, "plain"));
    }

    /**
     * A guard that reads the project judges a write against the documents the writer sees, and only those: Kira, who
     * sees Sam, may not name Ada after him; Lena, who does not, may, and learns nothing of Sam.
     */
    @Test
    void aProjectGuardReadsWhatTheWriterSees() {
        final ApiException refused = refusal(() -> this.renameAs(this.kira(), this.ada, "Sam"));
        assertThat(refused.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(refused.type()).isEqualTo(ProblemType.EDIT_REFUSED);
        assertThat(refused.getMessage()).isEqualTo(LedgerModule.NAME_TAKEN);
        assertThat(this.documents.read(this.projectId, this.ada, this.kira()).content().get("name").asString())
                .isEqualTo("Ada");

        this.renameAs(this.lena(), this.ada, "Sam");
        assertThat(this.documents.read(this.projectId, this.ada, this.kira()).content().get("name").asString())
                .isEqualTo("Sam");
        this.renameAs(this.kira(), this.ada, "Ada");
    }

    /**
     * The guard refuses a direct write that removes a person's row with a conflict, and nothing is stored; the module
     * itself may remove it.
     */
    @Test
    void theGuardRefusesAndNothingIsStored() {
        final JsonNode before = this.storedJson();
        final ApiException refused = refusal(() -> this.replaceAs(this.kira(), List.of(row("s", this.sam, SECRET),
                row("x", null, "plain"))));
        assertThat(refused.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(refused.type()).isEqualTo(ProblemType.EDIT_REFUSED);
        assertThat(refused.getMessage()).isEqualTo(LedgerModule.REFUSAL);
        assertThat(this.storedJson()).isEqualTo(before);
        final HttpTestClient.Answer rest = this.kiraBrowser.send("PUT", this.project + "/documents/" + this.ledger
                + "/content", "{\"dataVersion\":1,\"version\":" + this.version() + ",\"content\":"
                + ledger(new LedgerModule.Ledger(List.of(row("x", null, "plain")))) + "}");
        assertThat(rest.status()).as(rest.body()).isEqualTo(409);
        assertThat(rest.body()).contains("edit-refused");
        assertThat(this.storedJson()).isEqualTo(before);

        EditSources.call(EditSource.of(LedgerModule.ID), () -> this.documents.replace(this.projectId, this.ledger,
                ledger(new LedgerModule.Ledger(List.of(row("x", null, "plain")))), 1, this.version(),
                ContentChangeKind.EDIT, false, null, null, this.kira()));
        assertThat(ids(this.storedLedger())).containsExactly("x");
    }

    /**
     * A document created with content is judged by its type's guard like a write from the initial content: a person
     * named like one the creator sees is refused with a conflict and nothing is created, whether a person or an agent's
     * tool creates it. Only the project's owner restoring an archive's content is not asked, since the archive's
     * modules made it; anyone else restoring is.
     */
    @Test
    void aCreationIsJudgedByTheGuard() {
        final long before = this.rows.count();
        final ApiException refused = refusal(() -> this.create(null, LedgerModule.PEOPLE.name(), "Ada 2",
                person("Ada")));
        assertThat(refused.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(refused.type()).isEqualTo(ProblemType.EDIT_REFUSED);
        assertThat(refused.getMessage()).isEqualTo(LedgerModule.NAME_TAKEN);
        final ApiException agents = refusal(() -> EditSources.call(EditSource.of(LedgerModule.ID), () ->
                this.documents.createWithContent(this.projectId, null, null, LedgerModule.ID.value(),
                        LedgerModule.PEOPLE.name(), "Ada 3", 1, person("Ada"), this.lena())));
        assertThat(agents.type()).isEqualTo(ProblemType.EDIT_REFUSED);
        final ApiException lenas = refusal(() -> this.documents.createWithContent(this.projectId, null, null,
                LedgerModule.ID.value(), LedgerModule.PEOPLE.name(), "Ada 4", 1, person("Ada"), Map.of(), Map.of(),
                Map.of(), lost -> { }, this.lena()));
        assertThat(lenas.type()).isEqualTo(ProblemType.EDIT_REFUSED);
        assertThat(this.rows.count()).isEqualTo(before);

        final DocumentEntity restored = this.documents.createWithContent(this.projectId, null, null,
                LedgerModule.ID.value(), LedgerModule.PEOPLE.name(), "Ada 5", 1, person("Ada"), Map.of(), Map.of(),
                Map.of(), lost -> { }, this.kira());
        assertThat(this.rows.findById(restored.id())).isPresent();
    }

    /**
     * An agent's suggestion keeps what the module chose: a document it creates under an id gets that id once
     * accepted, and a value change its module proposed is judged as that module's, so the module may remove a
     * person's row by suggestion, while the same suggestion without the module is refused and changes nothing.
     */
    @Test
    void anAcceptedSuggestionKeepsTheModulesIdAndSource() {
        final Actor kiraAgent = this.agent(this.kira());
        final UUID chosen = UUID.randomUUID();
        final Suggestion create = this.suggestions.propose(kiraAgent, new SuggestionDraft(this.projectId, null,
                SuggestionKind.DOCUMENT, JSON.createObjectNode().put("action", "create").put("module",
                LedgerModule.ID.value()), null, JSON.createObjectNode().put("type", LedgerModule.PEOPLE.id())
                .put("name", "Chosen").put("id", chosen.toString()).set("content", person("Chosen")), null));
        assertThat(this.suggestions.accept(Actor.of(this.kira()), create.id()).outcome())
                .isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.rows.findById(chosen)).isPresent();

        final JsonNode samRow = this.storedJson().get("rows").get(1);
        final Suggestion direct = this.suggestions.propose(kiraAgent, new SuggestionDraft(this.projectId,
                this.ledger, SuggestionKind.PATH, JSON.createObjectNode().put("path", "/rows/{s}"), samRow,
                MissingNode.getInstance(), null));
        final JsonNode before = this.storedJson();
        assertThat(this.suggestions.accept(Actor.of(this.kira()), direct.id()).outcome())
                .isEqualTo(AcceptOutcome.REFUSED);
        assertThat(this.storedJson()).isEqualTo(before);
        final Suggestion moduleMade = this.suggestions.propose(kiraAgent, new SuggestionDraft(this.projectId,
                this.ledger, SuggestionKind.PATH, JSON.createObjectNode().put("path", "/rows/{s}").put("module",
                LedgerModule.ID.value()), samRow, MissingNode.getInstance(), null));
        assertThat(this.suggestions.accept(Actor.of(this.kira()), moduleMade.id()).outcome())
                .isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(ids(this.storedLedger())).containsExactly("a", "x");
    }

    /**
     * A value edit takes the same rules: Lena sets Ada's text, is refused on the unowned row, and Sam's row stays.
     */
    @Test
    void valueEditsKeepTheRules() {
        final PatchResult applied = this.patches.apply(Actor.of(this.lena()), List.of(new PathEdit(this.ledger,
                textOf("a"), StringNode.valueOf("ada text"), StringNode.valueOf("ada patched"))));
        assertThat(applied.applied()).as(applied.toString()).isTrue();
        final JsonNode before = this.storedJson();
        assertThatThrownBy(() -> this.patches.apply(Actor.of(this.lena()), List.of(new PathEdit(this.ledger,
                textOf("x"), StringNode.valueOf("plain"), StringNode.valueOf("plain patched")))))
                .isInstanceOfSatisfying(ApiException.class,
                        refused -> assertThat(refused.status()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(this.storedJson()).isEqualTo(before);
        assertThat(this.storedLedger().rows()).containsExactly(row("a", this.ada, "ada patched"),
                row("s", this.sam, SECRET), row("x", null, "plain"));
    }

    /**
     * Seeds of the chaos run.
     *
     * @return the seeds
     */
    @NotNull
    static Stream<Long> seeds() {
        return Seeds.of(3, 11, 23, 37, 41, 53, 67, 79, 83, 97, 101).boxed();
    }

    /**
     * Kira and Lena write at random through whole writes and value edits; against a model of the ledger, no row is
     * ever lost, Lena never reads Sam's row, and a refused write changes nothing.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    void randomWritesLoseAndShowNothing(final long seed) {
        final Random random = new Random(seed);
        List<LedgerModule.Row> model = new ArrayList<>(this.storedLedger().rows());
        int next = 0;
        for (int step = 0; step < 30; step++) {
            final boolean lena = random.nextBoolean();
            final UserEntity writer = lena ? this.lena() : this.kira();
            final List<LedgerModule.Row> seen = new ArrayList<>(this.readAs(writer).rows());
            final JsonNode before = this.storedJson();
            final List<LedgerModule.Row> written = new ArrayList<>(seen);
            final int pick = random.nextInt(seen.size());
            final LedgerModule.Row chosen = seen.get(pick);
            final String text = "t" + seed + "-" + step;
            final int kind = random.nextInt(5);
            switch (kind) {
                case 0 -> written.set(pick, new LedgerModule.Row(chosen.id(), chosen.owner(), text));
                case 1 -> written.remove(pick);
                case 2 -> written.add(random.nextInt(written.size() + 1), row("n" + seed + "-" + next++,
                        random.nextBoolean() ? null : this.ada, text));
                case 3 -> {
                    if (lena) {
                        written.add(row("s", this.ada, text));
                    } else {
                        written.set(pick, new LedgerModule.Row(chosen.id(), chosen.owner(), text + "k"));
                    }
                }
                default -> Collections.reverse(written);
            }
            final boolean patch = kind == 0 && random.nextBoolean();
            boolean stored;
            try {
                if (patch) {
                    stored = this.patches.apply(Actor.of(writer), List.of(new PathEdit(this.ledger,
                            textOf(chosen.id()), StringNode.valueOf(chosen.text()), StringNode.valueOf(text))))
                            .applied();
                } else {
                    this.replaceAs(writer, written);
                    stored = true;
                }
            } catch (final ApiException | WriteRefused refused) {
                stored = false;
            }
            final LedgerModule.Ledger now = this.storedLedger();
            if (!stored) {
                assertThat(this.storedJson()).as("seed %d step %d: a refused write changes nothing", seed, step)
                        .isEqualTo(before);
                continue;
            }
            if (lena) {
                // Lena changes no row order and stores no unchanged ledger: she may only change Ada's values.
                final List<String> kept = new ArrayList<>(ids(new LedgerModule.Ledger(model)));
                kept.retainAll(ids(now));
                final List<String> still = new ArrayList<>(ids(now));
                still.retainAll(kept);
                assertThat(still).as("seed %d step %d: Lena moves no row", seed, step).isEqualTo(kept);
                assertThat(this.storedJson()).as("seed %d step %d: Lena stores no unchanged ledger", seed, step)
                        .isNotEqualTo(before);
            }
            model = expected(model, written, lena);
            assertThat(now.rows()).as("seed %d step %d: the ledger is what the writer meant, with every row it did "
                    + "not see, in the order it meant", seed, step).containsExactlyElementsOf(model);
            assertThat(now.rows()).as("seed %d step %d: Sam's row is never lost", seed, step)
                    .anyMatch(each -> each.id().equals("s") && each.owner().equals(this.sam.toString()));
            assertThat(ids(this.readAs(this.lena()))).as("seed %d step %d: Lena never sees Sam's row", seed, step)
                    .doesNotContain("s");
        }
    }

    /**
     * In a ledger outside the locked folder, which Lena may change herself, Kira and Lena write at random, removing,
     * adding, reordering and changing rows; against a model of the ledger, Sam's row, which Lena does not see, keeps
     * its place after the row that stood before it, no row is lost, and a refused write changes nothing. Lena's
     * removals, additions and reorders are stored, not only refused.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    void aWriterWhoSeesNotEveryRowKeepsTheHiddenOnesInPlace(final long seed) {
        this.ledger = this.openLedger();
        final Random random = new Random(seed);
        List<LedgerModule.Row> model = new ArrayList<>(this.storedLedger().rows());
        int next = 0;
        int lenaMoves = 0;
        for (int step = 0; step < 30; step++) {
            final boolean lena = random.nextInt(3) > 0;
            final UserEntity writer = lena ? this.lena() : this.kira();
            final List<LedgerModule.Row> seen = new ArrayList<>(this.readAs(writer).rows());
            final JsonNode before = this.storedJson();
            final List<LedgerModule.Row> written = new ArrayList<>(seen);
            final String text = "o" + seed + "-" + step;
            final int kind = seen.isEmpty() ? 1 : random.nextInt(4);
            switch (kind) {
                case 0 -> {
                    final int pick = random.nextInt(seen.size());
                    final LedgerModule.Row chosen = seen.get(pick);
                    written.set(pick, new LedgerModule.Row(chosen.id(), chosen.owner(), text));
                }
                case 1 -> written.add(random.nextInt(written.size() + 1), row("n" + seed + "-" + next++,
                        random.nextBoolean() ? null : this.ada, text));
                case 2 -> {
                    final List<Integer> unowned = new ArrayList<>();
                    for (int index = 0; index < written.size(); index++) {
                        if (written.get(index).owner() == null) {
                            unowned.add(index);
                        }
                    }
                    if (unowned.isEmpty()) {
                        written.add(row("n" + seed + "-" + next++, null, text));
                    } else {
                        written.remove((int) unowned.get(random.nextInt(unowned.size())));
                    }
                }
                default -> Collections.shuffle(written, random);
            }
            boolean stored;
            try {
                this.replaceAs(writer, written);
                stored = true;
            } catch (final ApiException | WriteRefused refused) {
                stored = false;
            }
            final LedgerModule.Ledger now = this.storedLedger();
            if (!stored) {
                assertThat(this.storedJson()).as("seed %d step %d: a refused write changes nothing", seed, step)
                        .isEqualTo(before);
                continue;
            }
            if (lena && kind > 0
                    && !ids(new LedgerModule.Ledger(written)).equals(ids(new LedgerModule.Ledger(seen)))) {
                lenaMoves++;
            }
            model = expected(model, written, lena);
            assertThat(now.rows()).as("seed %d step %d: the ledger is what the writer meant, with Sam's row in its "
                    + "place", seed, step).containsExactlyElementsOf(model);
            assertThat(ids(this.readAs(this.lena()))).as("seed %d step %d: Lena never sees Sam's row", seed, step)
                    .doesNotContain("s");
        }
        assertThat(lenaMoves).as("seed %d: Lena's removals, additions and reorders are stored", seed).isPositive();
    }

    /**
     * Kira and Lena write the ledger outside the locked folder at the same moment from the same version, round after
     * round: one write wins, the other is refused as outdated, the ledger is the winner's with Sam's row in its place,
     * and no round waits without a bound.
     *
     * @param seed the seed
     * @throws Exception if a write does not finish in time
     */
    @ParameterizedTest
    @MethodSource("seeds")
    void twoWritersAtOnceLoseNothing(final long seed) throws Exception {
        this.ledger = this.openLedger();
        final Random random = new Random(seed);
        List<LedgerModule.Row> model = new ArrayList<>(this.storedLedger().rows());
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 6; round++) {
                final long version = this.version();
                final List<LedgerModule.Row> lenaWrites = new ArrayList<>(this.readAs(this.lena()).rows());
                lenaWrites.add(random.nextInt(lenaWrites.size() + 1), row("l" + seed + "-" + round, null, "by lena"));
                final List<LedgerModule.Row> kiraWrites = new ArrayList<>(this.readAs(this.kira()).rows());
                kiraWrites.add(random.nextInt(kiraWrites.size() + 1), row("k" + seed + "-" + round, null, "by kira"));
                Collections.shuffle(kiraWrites, random);
                final CountDownLatch start = new CountDownLatch(1);
                final Future<Boolean> lena = pool.submit(() -> this.writeAt(start, this.lena(), lenaWrites, version));
                final Future<Boolean> kira = pool.submit(() -> this.writeAt(start, this.kira(), kiraWrites, version));
                start.countDown();
                final boolean lenaWon = lena.get(Patience.seconds(30), TimeUnit.SECONDS);
                final boolean kiraWon = kira.get(Patience.seconds(30), TimeUnit.SECONDS);
                assertThat(lenaWon ^ kiraWon).as("seed %d round %d: exactly one write wins", seed, round).isTrue();
                model = lenaWon ? expected(model, lenaWrites, true) : expected(model, kiraWrites, false);
                assertThat(this.storedLedger().rows()).as("seed %d round %d: the winner's ledger with every row", seed,
                        round).containsExactlyElementsOf(model);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        }
    }

    /**
     * Writes the ledger's rows from a version once a start signal is given.
     *
     * @param start   the signal
     * @param user    the writer
     * @param rowsOf  the rows
     * @param version the version the write is based on
     * @return whether the write was stored; {@code false} if it was refused as outdated
     * @throws InterruptedException if the signal is not given in time
     */
    private boolean writeAt(@NotNull final CountDownLatch start,
                            @NotNull final UserEntity user,
                            @NotNull final List<LedgerModule.Row> rowsOf,
                            final long version) throws InterruptedException {
        assertThat(start.await(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        try {
            this.documents.replace(this.projectId, this.ledger, ledger(new LedgerModule.Ledger(rowsOf)), 1, version,
                    ContentChangeKind.EDIT, false, null, null, user);
            return true;
        } catch (final ApiException refused) {
            assertThat(refused.status()).as(refused.getMessage()).isEqualTo(HttpStatus.CONFLICT);
            return false;
        } catch (final ObjectOptimisticLockingFailureException raced) {
            return false;
        }
    }

    /**
     * Returns the rows the model expects after a stored write.
     *
     * @param model   the rows before
     * @param written the rows the writer sent
     * @param lena    whether Lena wrote
     * @return the rows after
     */
    @NotNull
    private List<LedgerModule.Row> expected(@NotNull final List<LedgerModule.Row> model,
                                            @NotNull final List<LedgerModule.Row> written,
                                            final boolean lena) {
        final List<LedgerModule.Row> result = new ArrayList<>();
        for (final LedgerModule.Row each : written) {
            if (!lena || !each.id().equals("s")) {
                result.add(each);
            }
        }
        if (lena) {
            // Sam's row, which Lena does not see, goes back after the row that stood before it.
            final int index = ids(new LedgerModule.Ledger(model)).indexOf("s");
            int at = 0;
            for (int earlier = index - 1; earlier >= 0 && at == 0; earlier--) {
                final String id = model.get(earlier).id();
                for (int found = 0; found < result.size(); found++) {
                    if (result.get(found).id().equals(id)) {
                        at = found + 1;
                        break;
                    }
                }
            }
            result.add(at, model.get(index));
        }
        return result;
    }

    /**
     * Renames a person as a writer.
     *
     * @param user     the writer
     * @param personId the person's document
     * @param name     the new name
     */
    private void renameAs(@NotNull final UserEntity user, @NotNull final UUID personId, @NotNull final String name) {
        this.documents.replace(this.projectId, personId, person(name), 1,
                this.rows.findById(personId).orElseThrow().version(), ContentChangeKind.EDIT, false, null, null, user);
    }

    /**
     * Replaces the ledger's rows as a person.
     *
     * @param user   the person
     * @param rowsOf the rows
     */
    private void replaceAs(@NotNull final UserEntity user, @NotNull final List<LedgerModule.Row> rowsOf) {
        this.documents.replace(this.projectId, this.ledger, ledger(new LedgerModule.Ledger(rowsOf)), 1,
                this.version(), ContentChangeKind.EDIT, false, null, null, user);
    }

    /**
     * Reads the ledger as a person.
     *
     * @param user the person
     * @return the ledger the person sees
     */
    @NotNull
    private LedgerModule.Ledger readAs(@NotNull final UserEntity user) {
        return decode(this.documents.read(this.projectId, this.ledger, user).content());
    }

    /**
     * Returns the stored ledger.
     *
     * @return the ledger, every row included
     */
    @NotNull
    private LedgerModule.Ledger storedLedger() {
        return decode(this.storedJson());
    }

    /**
     * Returns the stored content.
     *
     * @return the content as stored
     */
    @NotNull
    private JsonNode storedJson() {
        return JSON.readTree(this.rows.findById(this.ledger).orElseThrow().content());
    }

    /**
     * Returns the ledger's version.
     *
     * @return the version
     */
    private long version() {
        return this.rows.findById(this.ledger).orElseThrow().version();
    }

    /**
     * Returns Kira.
     *
     * @return Kira
     */
    @NotNull
    private UserEntity kira() {
        return this.users.findByUsername("kira" + this.run).orElseThrow();
    }

    /**
     * Returns Lena.
     *
     * @return Lena
     */
    @NotNull
    private UserEntity lena() {
        return this.users.findByUsername("lena" + this.run).orElseThrow();
    }

    /**
     * Creates a folder as Kira.
     *
     * @param name the name
     * @return its id
     */
    @NotNull
    private UUID folder(@NotNull final String name) {
        final HttpTestClient.Answer created = this.kiraBrowser.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.tree().get("id").asString());
    }

    /**
     * Restricts a folder.
     *
     * @param folder the folder
     * @param view   who may see it, or {@code null} for everyone
     * @param change who may change it, or {@code null} for everyone
     */
    private void restrict(@NotNull final UUID folder,
                          @Nullable final List<String> view,
                          @Nullable final List<String> change) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.kiraBrowser.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> body = new HashMap<>();
        body.put("view", view == null ? null : Map.of("restricted", true, "people", view));
        body.put("change", change == null ? null : Map.of("restricted", true, "people", change));
        body.put("version", version);
        final HttpTestClient.Answer set = this.kiraBrowser.send("PUT", path, HttpTestClient.json(body));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Creates a document as Kira.
     *
     * @param folder  its folder, or {@code null}
     * @param type    the type name
     * @param name    the name
     * @param content the content
     * @return its id
     */
    @NotNull
    private UUID create(@Nullable final UUID folder,
                        @NotNull final String type,
                        @NotNull final String name,
                        @NotNull final JsonNode content) {
        final DocumentEntity created = this.documents.createWithContent(this.projectId, null, folder,
                LedgerModule.ID.value(), type, name, 1, content, this.kira());
        return created.id();
    }

    /**
     * Expects a call to be refused.
     *
     * @param call the call
     * @return the refusal
     */
    @NotNull
    private static ApiException refusal(@NotNull final Runnable call) {
        try {
            call.run();
        } catch (final ApiException refused) {
            return refused;
        }
        throw new AssertionError("the call was not refused");
    }

    /**
     * Connects an agent of a person to the project, with every action on the ledger module.
     *
     * @param person the person
     * @return the agent acting for the person
     */
    @NotNull
    private Actor agent(@NotNull final UserEntity person) {
        AgentSignIn.agents(this.jdbc, true, false);
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(this.projectId.toString(),
                Optional.empty(), Optional.empty(), Map.of(LedgerModule.ID.value(), new ModuleGrant(List.of(),
                List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE), Map.of(), false)), false)));
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(person.id(),
                "test-client", "Claude", "claude.ai", "Claude", false, AgentMode.ACCEPT_ALL, grant));
        return new Actor(person, new AgentRef(connection.id(), "Claude", false, "test-client", null));
    }

    /**
     * Makes a value suggestion on the ledger.
     *
     * @param path     the place
     * @param base     the value it expects, or {@code null} for a new value
     * @param proposed the value it proposes
     * @return the draft
     */
    @NotNull
    private SuggestionDraft draft(@NotNull final String path,
                                  @Nullable final JsonNode base,
                                  @NotNull final JsonNode proposed) {
        return new SuggestionDraft(this.projectId, this.ledger, SuggestionKind.PATH,
                JSON.createObjectNode().put("path", path), base, proposed, null);
    }

    /**
     * Calls a tool as an agent and returns its result, which must not be an error.
     *
     * @param name  the tool
     * @param agent the agent
     * @return the structured result
     */
    @NotNull
    private JsonNode answer(@NotNull final String name, @NotNull final Actor agent) {
        return this.answer(name, agent, JSON.createObjectNode());
    }

    /**
     * Calls a tool on the project as an agent with arguments and returns its result, which must not be an error.
     *
     * @param name      the tool
     * @param agent     the agent
     * @param arguments the arguments besides the project
     * @return the structured result
     */
    @NotNull
    private JsonNode answer(@NotNull final String name,
                            @NotNull final Actor agent,
                            @NotNull final ObjectNode arguments) {
        final ToolOutcome outcome = this.dispatcher.call(agent, name, arguments.deepCopy().put("project",
                this.projectId.toString()), () -> false);
        assertThat(outcome.error()).as(name + ": " + outcome.text()).isFalse();
        return Objects.requireNonNull(outcome.structured());
    }

    /**
     * Returns the place of a row's text.
     *
     * @param id the row id
     * @return the place
     */
    @NotNull
    private static DocumentPath textOf(@NotNull final String id) {
        return DocumentPath.ROOT.property("rows").element(id).property("text");
    }

    /**
     * Returns the ids of a ledger's rows.
     *
     * @param ledger the ledger
     * @return the ids in order
     */
    @NotNull
    private static List<String> ids(@NotNull final LedgerModule.Ledger ledger) {
        return ledger.rows().stream().map(LedgerModule.Row::id).toList();
    }

    /**
     * Makes a row.
     *
     * @param id    the id
     * @param owner the owner, or {@code null}
     * @param text  the text
     * @return the row
     */
    @NotNull
    private static LedgerModule.Row row(@NotNull final String id, @Nullable final UUID owner,
                                        @NotNull final String text) {
        return new LedgerModule.Row(id, owner == null ? "" : owner.toString(), text);
    }

    /**
     * Encodes a person.
     *
     * @param name the name
     * @return the content
     */
    @NotNull
    private static JsonNode person(@NotNull final String name) {
        return LEDGER.document(LedgerModule.PEOPLE).orElseThrow().codec().encodeStart(JsonNodeOps.INSTANCE,
                new LedgerModule.Person(name)).getOrThrow(IllegalStateException::new);
    }

    /**
     * Encodes a ledger.
     *
     * @param ledger the ledger
     * @return the content
     */
    @NotNull
    private static JsonNode ledger(@NotNull final LedgerModule.Ledger ledger) {
        return LEDGER.document(LedgerModule.LEDGERS).orElseThrow().codec().encodeStart(JsonNodeOps.INSTANCE, ledger)
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Decodes a ledger.
     *
     * @param content the content
     * @return the ledger
     */
    @NotNull
    private static LedgerModule.Ledger decode(@NotNull final JsonNode content) {
        return LEDGER.document(LedgerModule.LEDGERS).orElseThrow().codec().parse(JsonNodeOps.INSTANCE, content)
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Builds the jar of the ledger module.
     *
     * @param name the directory name
     * @return the directory
     */
    @NotNull
    private static Path build(@NotNull final String name) {
        try {
            final Path directory = Files.createDirectories(Path.of("target", name));
            final Path classes = Path.of(Objects.requireNonNull(LedgerModule.class.getProtectionDomain()
                    .getCodeSource()).getLocation().toURI());
            final String packagePath = LedgerModule.class.getPackageName().replace('.', '/');
            final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(new LedgerModule()),
                    LedgerModule.class);
            try (OutputStream file = Files.newOutputStream(directory.resolve("ledger.jar"));
                 JarOutputStream jar = new JarOutputStream(file);
                 Stream<Path> files = Files.list(classes.resolve(packagePath))) {
                for (final Path classFile : files.filter(path -> path.toString().endsWith(".class")).sorted()
                        .toList()) {
                    jar.putNextEntry(new JarEntry(packagePath + "/" + classFile.getFileName()));
                    try (InputStream input = Files.newInputStream(classFile)) {
                        input.transferTo(jar);
                    }
                    jar.closeEntry();
                }
                jar.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
                jar.write(manifest.toJson().getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
            }
            return directory;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
