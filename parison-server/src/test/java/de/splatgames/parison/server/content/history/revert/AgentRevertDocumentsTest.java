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

package de.splatgames.parison.server.content.history.revert;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Undoing what an agent did to documents as a whole: created documents go to the trash, deleted ones come back,
 * names and folders go back, each only while nobody built on it, and one document the module refuses never stops the
 * rest. The documents are sheets of the contributor fixture, whose model requires a title.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:agentrevertdocs;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.history.prune-cron=-"})
@ActiveProfiles("test")
@Import({AgentRevertTest.Clocks.class, RevertAgents.Beans.class})
final class AgentRevertDocumentsTest {

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Undoes.
     */
    @Autowired
    private AgentRevert reverts;

    /**
     * Creates, changes and deletes documents.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Reads documents as they are.
     */
    @Autowired
    private DocumentRepository rows;

    /**
     * Creates and deletes folders.
     */
    @Autowired
    private FolderService folders;

    /**
     * Finds the people.
     */
    @Autowired
    private UserRepository users;

    /**
     * The server's clock.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Switches agents on and reads the trash.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agents' connections.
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
    private UserEntity jonas;

    /**
     * The project.
     */
    private UUID project;

    /**
     * A sheet the owner made.
     */
    private UUID harbor;

    /**
     * The first folder.
     */
    private UUID actOne;

    /**
     * The second folder.
     */
    private UUID actTwo;

    /**
     * The owner's agent.
     */
    private AgentRef agent;

    /**
     * The owner's browser.
     */
    private HttpTestClient owner;

    /**
     * The content of a new sheet, to make others from.
     */
    private JsonNode template;

    /**
     * Creates the test.
     */
    AgentRevertDocumentsTest() {
        // JUnit instantiates it.
    }

    /**
     * Points the server at the fixture's modules.
     *
     * @param registry the properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", () -> ContributorFixture.modulesDirectory().toString());
    }

    /**
     * Creates the project with two people, two folders, a sheet and the agent.
     */
    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = "d" + RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient owner = admin.createUser(this.port, "olga" + run);
        this.owner = owner;
        admin.createUser(this.port, "jonas" + run);
        final String created = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Undo " + run))).location();
        assertThat(owner.send("PUT", created + "/modules/" + ContributorFixture.ID, null).status()).isEqualTo(200);
        assertThat(owner.send("PUT", created + "/members/jonas" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        final HttpTestClient.Answer sheet = owner.send("POST", created + "/documents", HttpTestClient.json(Map.of(
                "module", ContributorFixture.ID, "type", "sheet", "name", "Harbor")));
        assertThat(sheet.status()).as(sheet.body()).isEqualTo(201);
        assertThat(owner.send("PUT", created + "/agent-policy", HttpTestClient.json(Map.of("loosestMode",
                "ACCEPT_ALL", "actions", List.of("READ", "COMMENT", "ADD", "CHANGE", "DELETE"), "acceptByOther",
                false))).status()).isEqualTo(200);
        this.project = UUID.fromString(created.substring(created.lastIndexOf('/') + 1));
        this.harbor = UUID.fromString(sheet.location().substring(sheet.location().lastIndexOf('/') + 1));
        this.olga = this.users.findByUsername("olga" + run).orElseThrow();
        this.template = this.documents.read(this.project, this.harbor, this.olga).content().deepCopy();
        this.jonas = this.users.findByUsername("jonas" + run).orElseThrow();
        this.actOne = this.folders.create(this.project, null, "Act 1", this.olga).id();
        this.actTwo = this.folders.create(this.project, null, "Act 2", this.olga).id();
        RevertAgents.switchAgents(this.jdbc, true);
        this.agent = RevertAgents.connect(this.connections, this.olga, this.project.toString(), ContributorFixture.ID,
                "Claude " + run);
    }

    /**
     * Switches agents off again.
     */
    @AfterEach
    void switchAgentsOff() {
        RevertAgents.switchAgents(this.jdbc, false);
    }

    /**
     * A document's summary names the agent of its latest change, alone and in the list, so a page of the person tells
     * the agent's change from one of the person's own; after the person's own change it names no agent.
     */
    @Test
    @DisplayName("a document's summary names the agent of its latest change, and none after the person's own")
    void summaryNamesTheAgent() {
        this.retitle(this.bot(), this.harbor, "Bot title");

        final String path = "/api/v1/projects/" + this.project + "/documents";
        final JsonNode alone = this.owner.send("GET", path + "/" + this.harbor, null).tree()
                .path("summary").path("updatedBy");
        assertThat(alone.path("username").asString()).isEqualTo(this.olga.username());
        assertThat(alone.path("agent").path("connectionId").asString())
                .isEqualTo(this.agent.connectionId().toString());
        assertThat(alone.path("agent").path("name").asString()).isEqualTo(this.agent.name());
        assertThat(alone.path("agent").path("personId").asString()).isEqualTo(this.olga.id().toString());
        assertThat(this.listed(path).path("agent").path("connectionId").asString())
                .isEqualTo(this.agent.connectionId().toString());

        this.retitle(Actor.of(this.olga), this.harbor, "Own title");

        assertThat(this.owner.send("GET", path + "/" + this.harbor, null).tree().path("summary").path("updatedBy")
                .has("agent")).as("the person's own change names no agent").isFalse();
        assertThat(this.listed(path).has("agent")).isFalse();
    }

    /**
     * Reads who last changed the harbor sheet from the project's document list.
     *
     * @param path the list's path
     * @return the sheet's {@code updatedBy}
     */
    @NotNull
    private JsonNode listed(@NotNull final String path) {
        for (final JsonNode summary : this.owner.send("GET", path, null).tree()) {
            if (summary.path("id").asString().equals(this.harbor.toString())) {
                return summary.path("updatedBy");
            }
        }
        throw new AssertionError("the list has no harbor sheet");
    }

    /**
     * A document the agent created goes to the trash as a whole; its values are not emptied one by one, which the
     * module refuses for a sheet without a title.
     */
    @Test
    @DisplayName("a document the agent created and nobody touched goes to the trash")
    void createdGoesToTrash() {
        final UUID made = this.create(this.bot(), null, "Bot sheet", "Made by the bot");

        final RevertPreview preview = this.preview(RevertWindow.ALL, null);
        assertThat(this.revertOf(preview, made).steps()).containsExactly(DocumentStep.undone(DocumentStep.Kind.CREATED,
                null, null));
        assertThat(this.revertOf(preview, made).undone()).as("its values are not undone one by one").isZero();
        final RevertResult result = this.run(RevertWindow.ALL, preview);

        assertThat(result.ran()).isTrue();
        assertThat(this.rows.findById(made)).isEmpty();
        assertThat(this.inTrash(made)).isTrue();
        assertThat(this.preview(RevertWindow.ALL, null).documents()).as("a second undo has nothing to do").isEmpty();
    }

    /**
     * The agent created one sheet and changed another; the undo trashes the one and puts the other's title back.
     */
    @Test
    @DisplayName("a created document never keeps the agent's other changes from being undone")
    void createdNeverBlocksTheRest() {
        final String before = this.title(this.harbor);
        this.create(this.bot(), null, "Bot sheet", "Made by the bot");
        this.retitle(this.bot(), this.harbor, "Bot title");

        final RevertResult result = this.run(RevertWindow.ALL, this.preview(RevertWindow.ALL, null));

        assertThat(result.ran()).isTrue();
        assertThat(this.title(this.harbor)).isEqualTo(before);
    }

    /**
     * A created document someone else wrote to stays, named with who; the person's own change counts as well.
     */
    @Test
    @DisplayName("a created document someone changed since stays, with who changed it")
    void createdChangedSinceStays() {
        final UUID made = this.create(this.bot(), this.actOne, "Notes", "By the bot");
        this.clock.advance(Duration.ofMinutes(1));
        this.retitle(Actor.of(this.jonas), made, "Jonas was here");

        final DocumentRevert revert = this.revertOf(this.preview(RevertWindow.ALL, null), made);
        final DocumentStep step = revert.steps().getFirst();
        assertThat(step.kind()).isEqualTo(DocumentStep.Kind.CREATED);
        assertThat(step.reason()).isEqualTo(DocumentStep.Reason.CHANGED_SINCE);
        assertThat(Objects.requireNonNull(step.by()).personId()).isEqualTo(this.jonas.id());

        assertThat(this.run(RevertWindow.ALL, this.preview(RevertWindow.ALL, null)).ran()).isTrue();
        assertThat(this.rows.findById(made)).isPresent();
        assertThat(this.title(made)).isEqualTo("Jonas was here");
    }

    /**
     * A document the agent deleted comes back with its id, and what the agent changed in it before is undone with it;
     * one the trash no longer keeps stays, saying so.
     */
    @Test
    @DisplayName("a document the agent deleted comes back from the trash while the trash keeps it")
    void deletedComesBack() {
        final String title = this.title(this.harbor);
        this.retitle(this.bot(), this.harbor, "Bot title before deleting");
        this.delete(this.bot(), this.harbor);
        final RevertPreview preview = this.preview(RevertWindow.ALL, null);
        final DocumentRevert revert = this.revertOf(preview, this.harbor);
        assertThat(revert.name()).isEqualTo("Harbor");
        assertThat(revert.steps()).containsExactly(DocumentStep.undone(DocumentStep.Kind.DELETED, null, null));

        final RevertResult result = this.run(RevertWindow.ALL, preview);
        assertThat(result.ran()).isTrue();
        assertThat(this.revertOf(new RevertPreview("-", result.documents(), 0), this.harbor).undone())
                .as("the title the agent changed before deleting it is undone and counted").isEqualTo(1);
        final DocumentEntity back = this.rows.findById(this.harbor).orElseThrow();
        assertThat(back.name()).isEqualTo("Harbor");
        assertThat(this.title(this.harbor)).isEqualTo(title);

        this.delete(this.bot(), this.harbor);
        this.clock.advance(FolderService.UNDO_WINDOW.plusMinutes(1));
        assertThat(this.revertOf(this.preview(RevertWindow.ALL, null), this.harbor).steps()).containsExactly(
                DocumentStep.stays(DocumentStep.Kind.DELETED, DocumentStep.Reason.TRASH_EMPTIED, null));
    }

    /**
     * Names and folders go back to what they were before the agent's renames and moves, through several of them, and
     * a person's later change of the content does not hold them back.
     */
    @Test
    @DisplayName("names and folders go back over several renames and moves")
    void renamedAndMovedGoBack() {
        this.move(Actor.of(this.olga), this.harbor, this.actOne);
        this.clock.advance(Duration.ofMinutes(1));
        this.rename(this.bot(), this.harbor, "Hafen");
        this.rename(this.bot(), this.harbor, "Port");
        this.move(this.bot(), this.harbor, this.actTwo);
        this.retitle(Actor.of(this.jonas), this.harbor, "Edited by Jonas");

        final DocumentRevert revert = this.revertOf(this.preview(RevertWindow.LAST_RUN, null), this.harbor);
        assertThat(revert.steps()).containsExactly(
                DocumentStep.undone(DocumentStep.Kind.RENAMED, "Harbor", null),
                DocumentStep.movedBack("Act 1", this.actOne));

        assertThat(this.run(RevertWindow.LAST_RUN, this.preview(RevertWindow.LAST_RUN, null)).ran()).isTrue();
        final DocumentEntity after = this.rows.findById(this.harbor).orElseThrow();
        assertThat(after.name()).isEqualTo("Harbor");
        assertThat(after.folderId()).isEqualTo(this.actOne);
        assertThat(this.title(this.harbor)).isEqualTo("Edited by Jonas");
        assertThat(this.preview(RevertWindow.ALL, null).documents()).as("names already back say nothing").isEmpty();
    }

    /**
     * A rename or move someone did after the agent keeps the agent's; a taken name or a gone folder keeps it too.
     */
    @Test
    @DisplayName("a name or folder stays when someone changed it since, the name is taken or the folder gone")
    void renamedOrMovedStays() {
        final UUID quests = this.create(Actor.of(this.olga), this.actTwo, "Quests", "Quests");
        final UUID items = this.create(Actor.of(this.olga), null, "Items", "Items");
        this.rename(this.bot(), this.harbor, "Hafen");
        this.rename(Actor.of(this.jonas), this.harbor, "Jonas's harbor");
        this.rename(this.bot(), items, "Loot");
        this.create(Actor.of(this.olga), null, "Items", "Another");
        this.move(this.bot(), quests, null);
        this.folders.delete(this.project, this.actTwo, null, this.folders.tree(this.project, this.olga).folders()
                .stream().filter(folder -> folder.id().equals(this.actTwo)).findFirst().orElseThrow().version(),
                this.olga);

        final RevertPreview preview = this.preview(RevertWindow.ALL, null);
        final DocumentStep renamed = this.revertOf(preview, this.harbor).steps().getFirst();
        assertThat(renamed.reason()).isEqualTo(DocumentStep.Reason.RENAMED_SINCE);
        assertThat(Objects.requireNonNull(renamed.by()).personId()).isEqualTo(this.jonas.id());
        assertThat(this.revertOf(preview, items).steps()).containsExactly(DocumentStep.stays(
                DocumentStep.Kind.RENAMED, DocumentStep.Reason.NAME_TAKEN, null));
        assertThat(this.revertOf(preview, quests).steps()).containsExactly(DocumentStep.stays(
                DocumentStep.Kind.MOVED, DocumentStep.Reason.FOLDER_GONE, null));

        assertThat(this.run(RevertWindow.ALL, preview).ran()).isTrue();
        assertThat(this.rows.findById(this.harbor).orElseThrow().name()).isEqualTo("Jonas's harbor");
        assertThat(this.rows.findById(items).orElseThrow().name()).isEqualTo("Loot");
        assertThat(this.rows.findById(quests).orElseThrow().folderId()).isNull();
    }

    /**
     * A rename between the preview and the run stores nothing; the fresh preview names who renamed it.
     */
    @Test
    @DisplayName("a rename between preview and run stores nothing and shows the fresh preview")
    void changeBetweenPreviewAndRun() {
        this.rename(this.bot(), this.harbor, "Hafen");
        final RevertPreview preview = this.preview(RevertWindow.ALL, null);
        this.rename(Actor.of(this.jonas), this.harbor, "Jonas's harbor");

        final RevertResult result = this.run(RevertWindow.ALL, preview);

        assertThat(result.ran()).isFalse();
        assertThat(this.rows.findById(this.harbor).orElseThrow().name()).isEqualTo("Jonas's harbor");
        assertThat(this.revertOf(Objects.requireNonNull(result.fresh()), this.harbor).steps().getFirst().reason())
                .isEqualTo(DocumentStep.Reason.RENAMED_SINCE);
    }

    /**
     * A document the agent created and deleted again is nothing to undo; another person finds none of the agent's
     * steps.
     */
    @Test
    @DisplayName("created and deleted again is nothing, and another person sees nothing")
    void nothingToUndo() {
        final UUID made = this.create(this.bot(), null, "Scratch", "Scratch");
        this.delete(this.bot(), made);
        this.rename(this.bot(), this.harbor, "Hafen");

        assertThat(this.preview(RevertWindow.ALL, made).documents()).isEmpty();
        assertThat(this.reverts.preview(Actor.of(this.jonas), new RevertScope(this.agent.connectionId(),
                RevertWindow.ALL, null)).documents()).isEmpty();
    }

    /**
     * Content the module refuses leaves that document alone as a whole, with the module's reason, while the rest of
     * the undo runs.
     */
    @Test
    @DisplayName("a document whose undone content the module refuses is left alone and the rest still runs")
    void refusedDocumentLeftAlone() {
        final String before = this.title(this.harbor);
        final UUID imported = this.create(Actor.of(this.olga), null, "Imported", "Imported");
        this.retitle(this.bot(), imported, "Bot made it whole");
        // A history row that says the title had no value before: undoing it would leave a sheet without a title.
        this.jdbc.update("update content_change set old_value = null, old_size = null where document_id = ? and "
                + "agent_connection_id is not null", imported);
        this.retitle(this.bot(), this.harbor, "Bot title");

        final RevertPreview preview = this.preview(RevertWindow.ALL, null);
        final DocumentRevert refused = this.revertOf(preview, imported);
        assertThat(refused.refused()).contains("title");
        assertThat(refused.undone()).isZero();
        final RevertResult result = this.run(RevertWindow.ALL, preview);

        assertThat(result.ran()).isTrue();
        assertThat(this.title(this.harbor)).isEqualTo(before);
        assertThat(this.title(imported)).isEqualTo("Bot made it whole");
    }

    /**
     * The seeds of the model run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(3, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
    }

    /**
     * Two people and the agent create, rename, move, retitle and delete documents at random; after undoing
     * everything, every document is where, as what and named as the model says, and a second undo does nothing.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("undoing an agent's document steps matches the model, with two people working alongside")
    void stepsMatchTheModel(final long seed) {
        final ChaosRun run = new ChaosRun("agent undo of document steps", seed);
        final Map<UUID, Doc> model = new LinkedHashMap<>();
        model.put(this.harbor, new Doc(false, "Harbor", null));
        final List<UUID> places = new ArrayList<>(List.of(this.actOne, this.actTwo));
        places.add(null);
        for (int step = 0; step < 30; step++) {
            this.clock.advance(Duration.ofSeconds(10L + run.below(200)));
            final int who = run.below(3);
            final Actor actor = who == 0 ? Actor.of(this.olga) : who == 1 ? Actor.of(this.jonas) : this.bot();
            final boolean bot = who == 2;
            final List<UUID> live = model.entrySet().stream().filter(entry -> entry.getValue().live())
                    .map(Map.Entry::getKey).toList();
            final int action = live.isEmpty() ? 0 : run.below(5);
            final String name = "n" + seed + "-" + step;
            if (action == 0) {
                final UUID folder = run.pick(places);
                run.step(actor.participant() + " creates " + name);
                final UUID id = this.create(actor, folder, name, name);
                model.put(id, new Doc(bot, name, folder));
                continue;
            }
            final UUID id = run.pick(live);
            final Doc doc = model.get(id);
            switch (action) {
                case 1 -> {
                    run.step(actor.participant() + " renames " + doc.name + " to " + name);
                    this.rename(actor, id, name);
                    doc.event(bot, "rename");
                    doc.renames.add(new Change(bot, doc.name));
                    doc.name = name;
                }
                case 2 -> {
                    final UUID folder = run.pick(places);
                    if (Objects.equals(folder, doc.folder)) {
                        continue;
                    }
                    run.step(actor.participant() + " moves " + doc.name);
                    this.move(actor, id, folder);
                    doc.event(bot, "move");
                    doc.moves.add(new Change(bot, doc.folder));
                    doc.folder = folder;
                }
                case 3 -> {
                    run.step(actor.participant() + " retitles " + doc.name);
                    this.retitle(actor, id, name);
                    doc.event(bot, "retitle");
                }
                default -> {
                    run.step(actor.participant() + " deletes " + doc.name);
                    this.delete(actor, id);
                    doc.event(bot, "delete");
                    doc.deletedByBot = bot;
                }
            }
        }
        run.step("undo everything");
        final RevertResult result = this.run(RevertWindow.ALL, this.preview(RevertWindow.ALL, null));
        run.require(result.ran(), () -> "the undo did not run although nothing changed: " + result);
        model.forEach((id, doc) -> {
            final Optional<DocumentEntity> now = this.rows.findById(id);
            final Doc expected = doc.expected();
            run.require(now.isPresent() == expected.live(), () -> doc.name + " should be " + (expected.live()
                    ? "in the project" : "in the trash") + "; events " + doc.events);
            if (now.isPresent()) {
                run.require(now.get().name().equals(expected.name), () -> doc.name + " is named " + now.get().name()
                        + ", the model says " + expected.name + "; events " + doc.events);
                run.require(Objects.equals(now.get().folderId(), expected.folder), () -> doc.name + " is in "
                        + now.get().folderId() + ", the model says " + expected.folder + "; events " + doc.events);
            }
        });
        final RevertPreview again = this.preview(RevertWindow.ALL, null);
        run.require(again.documents().stream().allMatch(revert -> revert.undone() == 0
                && revert.steps().stream().noneMatch(DocumentStep::undone)), () -> "a second undo still does "
                + again.documents());
    }

    /**
     * Returns the agent acting in a call of its own.
     *
     * @return the agent
     */
    @NotNull
    private Actor bot() {
        return new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
    }

    /**
     * Previews an undo by the owner.
     *
     * @param window   the window
     * @param document the one document, or {@code null}
     * @return the preview
     */
    @NotNull
    private RevertPreview preview(@NotNull final RevertWindow window, @Nullable final UUID document) {
        return this.reverts.preview(Actor.of(this.olga), new RevertScope(this.agent.connectionId(), window, document));
    }

    /**
     * Runs a previewed undo by the owner.
     *
     * @param window  the window, as previewed
     * @param preview the preview
     * @return the result
     */
    @NotNull
    private RevertResult run(@NotNull final RevertWindow window, @NotNull final RevertPreview preview) {
        return this.reverts.run(Actor.of(this.olga), new RevertScope(this.agent.connectionId(), window, null),
                preview.token());
    }

    /**
     * Finds a document in a preview.
     *
     * @param preview  the preview
     * @param document the document
     * @return its undo
     */
    @NotNull
    private DocumentRevert revertOf(@NotNull final RevertPreview preview, @NotNull final UUID document) {
        return preview.documents().stream().filter(revert -> revert.documentId().equals(document)).findFirst()
                .orElseThrow(() -> new AssertionError(document + " is not in " + preview.documents()));
    }

    /**
     * Creates a sheet with a title.
     *
     * @param actor  who creates it
     * @param folder the folder, or {@code null} for the top
     * @param name   the name
     * @param title  the title
     * @return the sheet
     */
    @NotNull
    private UUID create(@NotNull final Actor actor,
                        @Nullable final UUID folder,
                        @NotNull final String name,
                        @NotNull final String title) {
        this.clock.advance(Duration.ofSeconds(1));
        final ObjectNode content = (ObjectNode) this.template.deepCopy();
        content.put("title", title);
        return ActingAs.call(actor, () -> this.documents.createWithContent(this.project, null, folder,
                ContributorFixture.ID, "sheet", name, this.documents.definition(ContributorFixture.ID, "sheet")
                        .currentVersion().getVersion(), content, actor.person()).id());
    }

    /**
     * Renames a document.
     *
     * @param actor who renames it
     * @param id    the document
     * @param name  the new name
     */
    private void rename(@NotNull final Actor actor, @NotNull final UUID id, @NotNull final String name) {
        this.clock.advance(Duration.ofSeconds(1));
        ActingAs.call(actor, () -> this.documents.rename(this.project, id, name, this.version(id), actor.person()));
    }

    /**
     * Moves a document.
     *
     * @param actor  who moves it
     * @param id     the document
     * @param folder the folder, or {@code null} for the top
     */
    private void move(@NotNull final Actor actor, @NotNull final UUID id, @Nullable final UUID folder) {
        this.clock.advance(Duration.ofSeconds(1));
        ActingAs.call(actor, () -> this.documents.change(this.project, id, null, true, folder, this.version(id),
                actor.person()));
    }

    /**
     * Moves a document to the trash.
     *
     * @param actor who deletes it
     * @param id    the document
     */
    private void delete(@NotNull final Actor actor, @NotNull final UUID id) {
        this.clock.advance(Duration.ofSeconds(1));
        ActingAs.call(actor, () -> this.documents.delete(this.project, id, this.version(id), actor.person()));
    }

    /**
     * Changes a sheet's title.
     *
     * @param actor who changes it
     * @param id    the sheet
     * @param title the title
     */
    private void retitle(@NotNull final Actor actor, @NotNull final UUID id, @NotNull final String title) {
        this.clock.advance(Duration.ofSeconds(1));
        ActingAs.call(actor, () -> {
            final var read = this.documents.read(this.project, id, actor.person());
            final ObjectNode changed = (ObjectNode) read.content().deepCopy();
            changed.put("title", title);
            return this.documents.replace(this.project, id, changed, read.document().dataVersion(),
                    read.document().version(), ContentChangeKind.EDIT, false, null, null, actor.person());
        });
    }

    /**
     * Reads a sheet's title.
     *
     * @param id the sheet
     * @return the title
     */
    @NotNull
    private String title(@NotNull final UUID id) {
        final JsonNode content = this.documents.read(this.project, id, this.olga).content();
        return content.path("title").asString();
    }

    /**
     * Reads a document's version.
     *
     * @param id the document
     * @return the version
     */
    private long version(@NotNull final UUID id) {
        return this.rows.findById(id).orElseThrow().version();
    }

    /**
     * Tells whether the trash holds a document.
     *
     * @param id the document
     * @return {@code true} if it does
     */
    private boolean inTrash(@NotNull final UUID id) {
        return Objects.requireNonNull(this.jdbc.queryForObject("select count(*) from trashed_document where id = ?",
                Integer.class, id)) > 0;
    }

    /**
     * A rename or move in the model.
     *
     * @param bot    whether the agent did it
     * @param before the name or folder before it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Change(boolean bot, @Nullable Object before) {
    }

    /**
     * A document in the model.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Doc {

        /**
         * Whether the agent created it.
         */
        private final boolean createdByBot;

        /**
         * Its name now.
         */
        @NotNull
        private String name;

        /**
         * Its folder now.
         */
        @Nullable
        private UUID folder;

        /**
         * Whether it is in the trash, and whether the agent put it there.
         */
        @Nullable
        private Boolean deletedByBot;

        /**
         * Who did what to it after its creation: {@code bot:kind} or {@code person:kind}.
         */
        @NotNull
        private final List<String> events = new ArrayList<>();

        /**
         * Its renames.
         */
        @NotNull
        private final List<Change> renames = new ArrayList<>();

        /**
         * Its moves.
         */
        @NotNull
        private final List<Change> moves = new ArrayList<>();

        /**
         * Creates a document of the model.
         *
         * @param createdByBot whether the agent created it
         * @param name         its name
         * @param folder       its folder
         */
        Doc(final boolean createdByBot, @NotNull final String name, @Nullable final UUID folder) {
            this.createdByBot = createdByBot;
            this.name = name;
            this.folder = folder;
        }

        /**
         * Tells whether it is in the project.
         *
         * @return {@code true} unless it is in the trash
         */
        boolean live() {
            return this.deletedByBot == null;
        }

        /**
         * Records an event.
         *
         * @param bot  whether the agent did it
         * @param kind what
         */
        void event(final boolean bot, @NotNull final String kind) {
            this.events.add((bot ? "bot:" : "person:") + kind);
        }

        /**
         * Computes the document after undoing everything the agent did, by the rule.
         *
         * @return the expected document
         */
        @NotNull
        Doc expected() {
            final Doc after = new Doc(this.createdByBot, this.name, this.folder);
            after.deletedByBot = this.deletedByBot;
            if (this.createdByBot) {
                if (!this.live()) {
                    return after;
                }
                if (this.events.stream().allMatch(event -> event.startsWith("bot:"))) {
                    after.deletedByBot = Boolean.TRUE;
                    return after;
                }
            } else if (Boolean.TRUE.equals(this.deletedByBot)) {
                after.deletedByBot = null;
            } else if (!this.live()) {
                return after;
            }
            after.name = (String) Objects.requireNonNull(back(this.renames, this.name));
            after.folder = (UUID) back(this.moves, this.folder);
            return after;
        }

        /**
         * Finds what a name or folder goes back to: the value before the agent's last run of changes, when the newest
         * change is the agent's.
         *
         * @param changes the changes, oldest first
         * @param current the value now
         * @return the value after the undo
         */
        @Nullable
        private static Object back(@NotNull final List<Change> changes, @Nullable final Object current) {
            if (changes.isEmpty() || !changes.getLast().bot()) {
                return current;
            }
            int first = changes.size() - 1;
            while (first > 0 && changes.get(first - 1).bot()) {
                first--;
            }
            return changes.get(first).before();
        }
    }
}
