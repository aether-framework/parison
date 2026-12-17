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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.asset.service.AssetService;
import de.splatgames.parison.server.content.history.revert.AgentReverts;
import de.splatgames.parison.server.content.history.revert.RevertPreview;
import de.splatgames.parison.server.content.history.revert.RevertScope;
import de.splatgames.parison.server.content.history.revert.RevertWindow;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.content.ContentRig;
import de.splatgames.parison.server.platform.mcp.content.DeskFixture;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.service.RuleService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the core tools that work on the explorer's tree as a person does there: {@code folders_read},
 * {@code documents_move}, {@code document_rename}, {@code documents_trash}, {@code documents_restore},
 * {@code folder_create}, {@code folder_rename}, {@code folder_move}, {@code folders_trash} and
 * {@code folders_restore}, through the dispatcher as the endpoint runs them.
 *
 * <p>Each refusal is checked to have changed nothing: the place, name and trash state of every named entry are read
 * from the database before and after. The project is {@link ContentRig}'s: folders A and B, notes in each and at the
 * top, a ledger in A whose type is changed only through its module's tools.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class EntryToolsTest {

    /**
     * The directory with the core module jars and the fixture module jars.
     */
    private static final Path MODULES = modulesDirectory();

    /**
     * Writes and reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The core modules the agent's grant reaches besides the fixtures.
     */
    @NotNull
    private static final List<String> CORE = List.of("core.translation", "core.map", "core.world", "core.npc",
            "core.dialog", "core.cutscene", "core.story");

    /**
     * Every action.
     */
    @NotNull
    private static final List<Action> ALL = List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE);

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Sets module rules.
     */
    @Autowired
    private RuleService rules;

    /**
     * Stores agent connections.
     */
    @Autowired
    private AgentConnections connections;

    /**
     * Reads the database.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Runs tools as the endpoint does.
     */
    @Autowired
    private ToolDispatcher dispatcher;

    /**
     * Undoes an agent's work.
     */
    @Autowired
    private AgentReverts reverts;

    /**
     * Reads the server's limits for agents.
     */
    @Autowired
    private ServerSettings settings;

    /**
     * Counts what agents write per hour.
     */
    @Autowired
    private CallBudgets budgets;

    /**
     * Uploads files.
     */
    @Autowired
    private AssetService assets;

    /**
     * Builds the project and connects agents.
     */
    private ContentRig rig;

    /**
     * The project.
     */
    private ContentRig.World world;

    /**
     * The agent under test, with every action on every module, storing at once.
     */
    private Actor agent;

    /**
     * Points the server at the directory with the module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Puts the core modules and the fixture modules into one directory, once per test JVM.
     *
     * @return the directory
     */
    @NotNull
    private static Path modulesDirectory() {
        final Path directory = Path.of("target", "entry-modules-" + System.getProperty("parison.test.fork", "1"));
        try {
            Files.createDirectories(directory);
            for (final Path source : List.of(Path.of(System.getProperty("parison.test.modules")),
                    DeskFixture.modulesDirectory())) {
                try (DirectoryStream<Path> jars = Files.newDirectoryStream(source, "*.jar")) {
                    for (final Path jar : jars) {
                        final Path copy = directory.resolve(jar.getFileName() + ".tmp");
                        Files.copy(jar, copy, StandardCopyOption.REPLACE_EXISTING);
                        Files.move(copy, directory.resolve(jar.getFileName().toString()),
                                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    }
                }
            }
        } catch (final IOException failed) {
            throw new UncheckedIOException(failed);
        }
        return directory;
    }

    /**
     * Sets up the project and connects the agent with every action on the fixtures and the core modules.
     */
    @BeforeEach
    void setUp() {
        this.rig = new ContentRig(this.port, this.users, this.rules, this.connections, this.jdbc);
        this.world = this.rig.world("EDITOR");
        // The project's agent policy leaves deleting out until its owner allows it.
        final HttpTestClient.Answer policy = this.world.admin().send("PUT", this.world.path() + "/agent-policy",
                HttpTestClient.json(Map.of("loosestMode", "ACCEPT_ALL", "actions", List.of("READ", "COMMENT", "ADD",
                        "CHANGE", "DELETE"), "acceptByOther", false)));
        assertThat(policy.status()).as(policy.body()).isEqualTo(200);
        this.agent = this.rig.connect(this.world, "Ordner", AgentMode.ACCEPT_ALL, this.grant(ALL, false));
    }

    @Test
    @DisplayName("folders_read lists the folders the agent sees, empty ones included, and not hidden ones")
    void readsFolders() {
        final String empty = this.answer("folder_create", this.args("name", "Leer")).path("folder").asString();
        JsonNode read = this.answer("folders_read", this.args());
        assertThat(read.path("topChangeable").asBoolean()).isTrue();
        assertThat(names(read)).containsExactly("A", "B", "Leer");
        assertThat(read.path("folders").get(2).path("id").asString()).isEqualTo(empty);
        assertThat(read.path("folders").get(2).path("parent").asString()).isEqualTo("top");

        this.rig.hide(this.world, this.world.folderB(), this.world.versionB());
        read = this.answer("folders_read", this.args());
        assertThat(names(read)).containsExactly("A", "Leer");
    }

    @Test
    @DisplayName("documents move together into a folder, in the agent's history, and undoing the agent's work moves "
            + "them back")
    void movesDocuments() {
        final UUID top = this.world.doc("noteTop").id();
        final UUID a = this.world.doc("noteA").id();
        final JsonNode moved = this.answer("documents_move", this.args("documents", List.of(top.toString(),
                a.toString()), "folder", this.world.folderB().toString()));
        assertThat(moved.path("stored").asInt()).isEqualTo(2);
        assertThat(this.folderOf(top)).isEqualTo(this.world.folderB());
        assertThat(this.folderOf(a)).isEqualTo(this.world.folderB());
        assertThat(this.changedBy(top)).as("the move is the agent's").isEqualTo(this.connection());

        this.undoAll();
        assertThat(this.folderOf(top)).isNull();
        assertThat(this.folderOf(a)).isEqualTo(this.world.folderA());

        this.answer("documents_move", this.args("documents", List.of(a.toString()), "folder", "top"));
        assertThat(this.folderOf(a)).isNull();
    }

    @Test
    @DisplayName("a move is refused whole, with nothing moved, for each rule the explorer keeps")
    void moveRefusals() {
        final String top = this.world.doc("noteTop").id().toString();
        final String a = this.world.doc("noteA").id().toString();
        final String ledger = this.world.doc("ledgerA").id().toString();
        final String b = this.world.folderB().toString();
        // A note named like the one in A waits in B: the name is taken there.
        this.create("zz note a", this.world.folderB());
        final Map<String, UUID> before = this.places();

        this.refused("documents_move", this.args("documents", List.of(top, ledger), "folder", b), "only through");
        this.refused("documents_move", this.args("documents", List.of(top, UUID.randomUUID().toString()),
                "folder", b), "There is no document");
        this.refused("documents_move", this.args("documents", List.of(top, top), "folder", b), "twice");
        this.refused("documents_move", this.args("documents", List.of(top), "folder", UUID.randomUUID()
                .toString()), "There is no folder");
        final List<String> many = new ArrayList<>();
        for (int index = 0; index < 201; index++) {
            many.add(UUID.randomUUID().toString());
        }
        this.refused("documents_move", this.args("documents", many, "folder", b), "at most 200");
        this.refused("documents_move", this.args("documents", List.of(top, a), "folder", b), "is taken");

        final ContentRig.World other = this.rig.world("EDITOR");
        this.refused("documents_move", this.args("documents", List.of(other.doc("noteTop").id().toString()),
                "folder", b), "There is no document");
        assertThat(this.places()).isEqualTo(before);

        this.rig.hide(this.world, this.world.folderB(), this.world.versionB());
        this.refused("documents_move", this.args("documents", List.of(top), "folder", b), "There is no folder");
        assertThat(this.places()).isEqualTo(before);
    }

    @Test
    @DisplayName("a rename is stored under the agent, refused for a taken name, and undone with the agent's work")
    void renamesDocument() {
        final UUID top = this.world.doc("noteTop").id();
        assertThat(this.answer("document_rename", this.args("document", top.toString(), "name", "Hafen"))
                .path("name").asString()).isEqualTo("Hafen");
        assertThat(this.nameOf(top)).isEqualTo("Hafen");
        this.refused("document_rename", this.args("document", top.toString(), "name", "zz roster top"), "is taken");
        this.refused("document_rename", this.args("document", top.toString(), "name", " "), "Nothing was changed");
        this.refused("document_rename", this.args("document", this.world.doc("ledgerA").id().toString(), "name",
                "Kasse"), "only through");
        assertThat(this.nameOf(top)).isEqualTo("Hafen");
        this.undoAll();
        assertThat(this.nameOf(top)).isEqualTo("zz note top");
    }

    @Test
    @DisplayName("documents go to the trash together and come back with documents_restore; one bad item trashes "
            + "nothing")
    void trashesAndRestoresDocuments() {
        final String top = this.world.doc("noteTop").id().toString();
        final String a = this.world.doc("noteA").id().toString();
        this.refused("documents_trash", this.args("documents", List.of(top, this.world.doc("ledgerA").id()
                .toString())), "only through");
        assertThat(this.trashed(top)).isFalse();

        final JsonNode trashed = this.answer("documents_trash", this.args("documents", List.of(top, a)));
        assertThat(trashed.path("deletion").asString()).isNotBlank();
        assertThat(this.trashed(top)).isTrue();
        assertThat(this.trashed(a)).isTrue();
        this.refused("documents_trash", this.args("documents", List.of(top)), "There is no document");
        this.refused("documents_move", this.args("documents", List.of(top), "folder", "top"), "There is no document");

        final JsonNode back = this.answer("documents_restore", this.args("documents", List.of(a)));
        assertThat(back.path("documents").asInt()).as("the whole deletion comes back").isEqualTo(2);
        assertThat(this.trashed(top)).isFalse();
        assertThat(this.folderOf(UUID.fromString(a))).isEqualTo(this.world.folderA());
        this.refused("documents_restore", this.args("documents", List.of(a)), "There is no document");
    }

    @Test
    @DisplayName("undoing the agent's work brings back what it trashed")
    void undoBringsBackTrashed() {
        final String top = this.world.doc("noteTop").id().toString();
        this.answer("documents_trash", this.args("documents", List.of(top)));
        assertThat(this.trashed(top)).isTrue();
        this.undoAll();
        assertThat(this.trashed(top)).isFalse();
    }

    @Test
    @DisplayName("without the right to delete, trashing is refused and nothing goes")
    void trashNeedsTheRight() {
        final Actor reader = this.rig.connect(this.world, "Leser", AgentMode.ACCEPT_ALL,
                this.grant(List.of(Action.READ, Action.CHANGE), false));
        final String top = this.world.doc("noteTop").id().toString();
        assertThat(this.call("documents_trash", this.args("documents", List.of(top)), reader).error()).isTrue();
        assertThat(this.call("folders_trash", this.args("folders", List.of(this.world.folderB().toString())),
                reader).error()).isTrue();
        assertThat(this.trashed(top)).isFalse();
        assertThat(this.folderTrashed(this.world.folderB())).isFalse();
    }

    @Test
    @DisplayName("asked to suggest, a move waits for review and nothing moves; folders and files cannot wait")
    void suggestsMoves() {
        final UUID top = this.world.doc("noteTop").id();
        // A suggestion names the version it was made on, so the note is changed once first.
        this.answer("document_rename", this.args("document", top.toString(), "name", "Hafen"));
        final long suggestionsBefore = this.suggestions();
        final JsonNode suggested = this.answer("documents_move", this.args("documents", List.of(top.toString()),
                "folder", this.world.folderA().toString(), "suggest", true));
        assertThat(suggested.path("suggested").asInt()).isEqualTo(1);
        assertThat(this.suggestions()).isEqualTo(suggestionsBefore + 1);
        assertThat(this.folderOf(top)).isNull();

        final Actor careful = this.rig.connect(this.world, "Vorsichtig", AgentMode.SUGGEST_FIRST,
                this.grant(ALL, false));
        final ToolOutcome folder = this.call("folder_create", this.args("name", "Neu"), careful);
        assertThat(folder.error()).isTrue();
        assertThat(folder.text()).contains("cannot wait for review", "Nothing was changed");
        assertThat(this.folders("Neu")).isZero();
    }

    @Test
    @DisplayName("a move that would be stored in part and suggested in part is refused whole")
    void refusesSplitRouting() {
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), ALL, Map.of(), true));
        modules.put(ContributorFixture.ID, new ModuleGrant(List.of(), ALL, Map.of(), false));
        final Actor split = this.rig.connect(this.world, "Geteilt", AgentMode.SUGGEST_PER_AREA,
                new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(), Optional.empty(),
                        Optional.empty(), modules, false))));
        final UUID note = this.world.doc("noteTop").id();
        final UUID roster = this.world.doc("rosterTop").id();
        this.answer("document_rename", this.args("document", note.toString(), "name", "Hafen"));
        this.answer("document_rename", this.args("document", roster.toString(), "name", "Liste"));
        final long suggestionsBefore = this.suggestions();
        final ToolOutcome outcome = this.call("documents_move", this.args("documents", List.of(note.toString(),
                roster.toString()), "folder", this.world.folderA().toString()), split);
        assertThat(outcome.error()).as(outcome.text()).isTrue();
        assertThat(this.folderOf(note)).isNull();
        assertThat(this.folderOf(roster)).isNull();
        assertThat(this.suggestions()).isEqualTo(suggestionsBefore);
    }

    @Test
    @DisplayName("folders are created, renamed and moved as in the explorer; a cycle or a taken name is refused")
    void worksOnFolders() {
        final String outer = this.answer("folder_create", this.args("name", "Welt")).path("folder").asString();
        assertThat(this.jdbc.sql("select agent_connection_id from folder where id = ?").param(UUID.fromString(outer))
                .query(UUID.class).single()).as("the folder is the agent's").isEqualTo(this.connection());
        final String inner = this.answer("folder_create", this.args("name", "Orte", "parent", outer))
                .path("folder").asString();
        this.refused("folder_create", this.args("name", "Welt"), "is taken");
        this.refused("folder_rename", this.args("folder", inner, "name", " "), "Nothing was changed");
        this.answer("folder_rename", this.args("folder", inner, "name", "Städte"));
        assertThat(this.folders("Städte")).isEqualTo(1);

        this.refused("folder_move", this.args("folder", outer, "parent", inner), "Nothing was changed");
        this.refused("folder_move", this.args("folder", outer, "parent", outer), "Nothing was changed");
        assertThat(this.parentOf(UUID.fromString(outer))).isNull();

        final JsonNode moved = this.answer("folder_move", this.args("folder", inner, "parent", "top"));
        assertThat(moved.path("parent").asString()).isEqualTo("top");
        assertThat(moved.path("from").asString()).isEqualTo(outer);
    }

    @Test
    @DisplayName("folders go to the trash with their contents and come back with them; a folder holding a type kept "
            + "to its module's tools is refused")
    void trashesAndRestoresFolders() {
        this.refused("folders_trash", this.args("folders", List.of(this.world.folderA().toString())),
                "only through");
        assertThat(this.folderTrashed(this.world.folderA())).isFalse();

        final String b = this.world.folderB().toString();
        final JsonNode trashed = this.answer("folders_trash", this.args("folders", List.of(b)));
        assertThat(trashed.path("documents").asInt()).isEqualTo(2);
        assertThat(this.folderTrashed(this.world.folderB())).isTrue();
        assertThat(this.trashed(this.world.doc("noteB").id().toString())).isTrue();
        this.refused("folders_trash", this.args("folders", List.of(b)), "There is no folder");
        this.refused("documents_restore", this.args("documents", List.of(this.world.doc("noteTop").id()
                .toString())), "There is no document");

        final JsonNode back = this.answer("folders_restore", this.args("folders", List.of(b)));
        assertThat(back.path("folders").asInt()).isEqualTo(1);
        assertThat(back.path("documents").asInt()).isEqualTo(2);
        assertThat(this.folderTrashed(this.world.folderB())).isFalse();
        assertThat(this.folderOf(this.world.doc("sheetB").id())).isEqualTo(this.world.folderB());
    }

    @Test
    @DisplayName("files move, go to the trash and come back with the documents' tools")
    void worksOnFiles() {
        final UUID file = this.assets.upload(this.world.project(), null, new AssetService.Incoming("bild.png",
                () -> new ByteArrayInputStream(png())), this.world.person()).id();
        final String id = file.toString();
        this.answer("documents_move", this.args("files", List.of(id), "folder", this.world.folderA().toString()));
        assertThat(this.jdbc.sql("select folder_id from asset where id = ?").param(file).query(UUID.class)
                .optional()).contains(this.world.folderA());
        this.refused("documents_move", this.args("files", List.of(id), "folder", "top", "suggest", true),
                "cannot wait");

        this.answer("documents_trash", this.args("files", List.of(id)));
        assertThat(this.jdbc.sql("select count(*) from asset where id = ?").param(file).query(Long.class).single())
                .isZero();
        this.answer("documents_restore", this.args("files", List.of(id)));
        assertThat(this.jdbc.sql("select count(*) from asset where id = ?").param(file).query(Long.class).single())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("a character trashed with the generic tool keeps its texts set aside and gets them back on restore")
    void characterKeepsItsTexts() {
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc")) {
            final HttpTestClient.Answer enabled = this.world.admin().send("PUT", this.world.path() + "/modules/"
                    + module, null);
            assertThat(enabled.status()).as(enabled.body()).isBetween(200, 204);
        }
        final String mira = this.answer("document_create", this.args("module", "core.npc", "type", "character",
                "name", "Mira")).path("document").asString();
        this.answer("document_texts_change", this.args("changes", List.of(Map.of("document", mira, "slot", "name",
                "from", "", "text", "Mira Sonnenbach"))));
        assertThat(this.aside(mira)).containsExactly(false);

        this.answer("documents_trash", this.args("documents", List.of(mira)));
        assertThat(this.aside(mira)).as("the texts are set aside, not lost").containsExactly(true);
        this.answer("documents_restore", this.args("documents", List.of(mira)));
        assertThat(this.aside(mira)).containsExactly(false);
        assertThat(this.entries().toString()).contains("Mira Sonnenbach");
    }

    @Test
    @DisplayName("an agent builds a folder, creates documents in it, moves, renames, trashes and restores them")
    void wholeScenario() {
        final String world = this.answer("folder_create", this.args("name", "Welt")).path("folder").asString();
        final String places = this.answer("folder_create", this.args("name", "Orte", "parent", world))
                .path("folder").asString();
        final List<String> notes = new ArrayList<>();
        for (final String name : List.of("Hafen", "Markt", "Turm")) {
            notes.add(this.answer("document_create", this.args("module", DeskFixture.ID, "type", "note", "name", name,
                    "folder", world)).path("document").asString());
        }
        this.answer("documents_move", this.args("documents", notes, "folder", places));
        this.answer("document_rename", this.args("document", notes.getFirst(), "name", "Alter Hafen"));
        this.answer("documents_trash", this.args("documents", List.of(notes.get(1))));
        assertThat(this.answer("documents_read", this.args()).toString()).contains("Alter Hafen", "Turm")
                .doesNotContain("Markt");
        this.answer("documents_restore", this.args("documents", List.of(notes.get(1))));
        this.answer("folders_trash", this.args("folders", List.of(world)));
        assertThat(notes.stream().allMatch(this::trashed)).isTrue();
        this.answer("folders_restore", this.args("folders", List.of(world)));
        assertThat(notes.stream().noneMatch(this::trashed)).isTrue();
        assertThat(this.folderOf(UUID.fromString(notes.getLast()))).isEqualTo(UUID.fromString(places));
        assertThat(this.nameOf(UUID.fromString(notes.getFirst()))).isEqualTo("Alter Hafen");
    }

    @Test
    @DisplayName("an agent that may change only inside folder B undoes its own folders_trash of a folder in B, and "
            + "the document comes back into that folder under B")
    void undoesFolderTrashInsideItsFolder() {
        final String inner = this.answer("folder_create", this.args("name", "Innen", "parent",
                this.world.folderB().toString())).path("folder").asString();
        final UUID note = this.world.doc("noteB").id();
        this.answer("documents_move", this.args("documents", List.of(note.toString()), "folder", inner));
        final Actor limited = this.rig.connect(this.world, "Nur B", AgentMode.ACCEPT_ALL,
                this.grant(ALL, false, Optional.of(List.of(this.world.folderB().toString()))));
        final ToolOutcome trashed = this.call("folders_trash", this.args("folders", List.of(inner)), limited);
        assertThat(trashed.error()).as(trashed.text()).isFalse();
        assertThat(this.trashed(note.toString())).isTrue();

        final ToolOutcome preview = this.call("agent_work_undo", Map.of("window", "ALL"), limited);
        assertThat(preview.error()).as(preview.text()).isFalse();
        final JsonNode shown = Objects.requireNonNull(preview.structured());
        assertThat(shown.has("outOfReach")).as(shown.toString()).isFalse();
        assertThat(shown.toString()).doesNotContain("NOT_ALLOWED");
        final ToolOutcome ran = this.call("agent_work_undo", Map.of("window", "ALL", "token",
                shown.path("token").asString()), limited);
        assertThat(ran.error()).as(ran.text()).isFalse();
        assertThat(Objects.requireNonNull(ran.structured()).path("ran").asBoolean()).isTrue();
        assertThat(this.folderTrashed(UUID.fromString(inner))).isFalse();
        assertThat(this.parentOf(UUID.fromString(inner))).isEqualTo(this.world.folderB());
        assertThat(this.folderOf(note)).isEqualTo(UUID.fromString(inner));
    }

    @Test
    @DisplayName("an agent with the full grant undoes its own documents_trash, documents_move and folders_trash at the "
            + "top with agent_work_undo")
    void undoesItsOwnTreeWorkAtTheTop() {
        final UUID top = this.world.doc("noteTop").id();
        final UUID roster = this.world.doc("rosterTop").id();
        this.answer("documents_trash", this.args("documents", List.of(top.toString())));
        this.answer("documents_move", this.args("documents", List.of(roster.toString()), "folder",
                this.world.folderA().toString()));
        this.answer("folders_trash", this.args("folders", List.of(this.world.folderB().toString())));

        final JsonNode preview = this.answer("agent_work_undo", Map.of("window", "ALL"));
        assertThat(preview.has("outOfReach")).as(preview.toString()).isFalse();
        final JsonNode ran = this.answer("agent_work_undo", Map.of("window", "ALL", "token",
                preview.path("token").asString()));
        assertThat(ran.path("ran").asBoolean()).as(ran.toString()).isTrue();
        assertThat(this.trashed(top.toString())).isFalse();
        assertThat(this.folderOf(roster)).isNull();
        assertThat(this.folderTrashed(this.world.folderB())).isFalse();
        assertThat(this.folderOf(this.world.doc("noteB").id())).isEqualTo(this.world.folderB());
        assertThat(this.folderOf(this.world.doc("sheetB").id())).isEqualTo(this.world.folderB());
    }

    @Test
    @DisplayName("an agent that may change only inside folder B undoes its own documents_trash, documents_move, "
            + "document_rename and folders_trash with agent_work_undo, the rename inside the trashed folder included")
    void undoesItsOwnTreeWork() {
        final String inner = this.answer("folder_create", this.args("name", "Innen", "parent",
                this.world.folderB().toString())).path("folder").asString();
        final UUID note = this.world.doc("noteB").id();
        final UUID sheet = this.world.doc("sheetB").id();
        this.answer("documents_move", this.args("documents", List.of(note.toString()), "folder", inner));
        this.create("Zettel", this.world.folderB());
        final UUID slip = this.documentNamed("Zettel");
        final String noteName = this.nameOf(note);
        final Actor limited = this.rig.connect(this.world, "Nur B", AgentMode.ACCEPT_ALL,
                this.grant(ALL, false, Optional.of(List.of(this.world.folderB().toString()))));
        for (final Map.Entry<String, Map<String, Object>> step : List.of(
                Map.entry("documents_trash", this.args("documents", List.of(slip.toString()))),
                Map.entry("documents_move", this.args("documents", List.of(sheet.toString()), "folder", inner)),
                Map.entry("document_rename", this.args("document", note.toString(), "name", "Umbenannt")),
                Map.entry("folders_trash", this.args("folders", List.of(inner))))) {
            final ToolOutcome done = this.call(step.getKey(), step.getValue(), limited);
            assertThat(done.error()).as(step.getKey() + ": " + done.text()).isFalse();
        }

        final ToolOutcome preview = this.call("agent_work_undo", Map.of("window", "ALL"), limited);
        assertThat(preview.error()).as(preview.text()).isFalse();
        final JsonNode shown = Objects.requireNonNull(preview.structured());
        assertThat(shown.has("outOfReach")).as(shown.toString()).isFalse();
        assertThat(shown.toString()).doesNotContain("NOT_ALLOWED");
        final ToolOutcome ran = this.call("agent_work_undo", Map.of("window", "ALL", "token",
                shown.path("token").asString()), limited);
        assertThat(ran.error()).as(ran.text()).isFalse();
        assertThat(Objects.requireNonNull(ran.structured()).path("ran").asBoolean()).as(ran.text()).isTrue();
        assertThat(this.trashed(slip.toString())).isFalse();
        assertThat(this.folderOf(slip)).isEqualTo(this.world.folderB());
        assertThat(this.folderTrashed(UUID.fromString(inner))).isFalse();
        assertThat(this.parentOf(UUID.fromString(inner))).isEqualTo(this.world.folderB());
        assertThat(this.folderOf(sheet)).isEqualTo(this.world.folderB());
        assertThat(this.folderOf(note)).isEqualTo(UUID.fromString(inner));
        assertThat(this.nameOf(note)).as("the rename is undone after the folder is back").isEqualTo(noteName);
    }

    @Test
    @DisplayName("agent_work_undo shows a rename back inside a folder that comes back from the trash as refused when "
            + "what comes back with it has the name, and the run does what the preview showed")
    void undoChecksTheNameInAFolderThatComesBack() {
        final String inner = this.answer("folder_create", this.args("name", "Innen", "parent",
                this.world.folderB().toString())).path("folder").asString();
        final UUID note = this.world.doc("noteB").id();
        final UUID sheet = this.world.doc("sheetB").id();
        this.answer("documents_move", this.args("documents", List.of(note.toString(), sheet.toString()), "folder",
                inner));
        final String noteName = this.nameOf(note);
        final Actor agent = this.rig.connect(this.world, "Umbenenner", AgentMode.ACCEPT_ALL, this.grant(ALL, false));
        final ToolOutcome renamed = this.call("document_rename", this.args("document", note.toString(), "name",
                "Umbenannt"), agent);
        assertThat(renamed.error()).as(renamed.text()).isFalse();
        // Another connection gives the name the note had to the sheet beside it.
        this.answer("document_rename", this.args("document", sheet.toString(), "name", noteName));
        final ToolOutcome trashed = this.call("folders_trash", this.args("folders", List.of(inner)), agent);
        assertThat(trashed.error()).as(trashed.text()).isFalse();

        final ToolOutcome preview = this.call("agent_work_undo", Map.of("window", "ALL"), agent);
        assertThat(preview.error()).as(preview.text()).isFalse();
        final JsonNode shown = Objects.requireNonNull(preview.structured());
        assertThat(shown.toString()).as("the name is taken in the folder that comes back").contains("NAME_TAKEN");
        final ToolOutcome ran = this.call("agent_work_undo", Map.of("window", "ALL", "token",
                shown.path("token").asString()), agent);
        assertThat(ran.error()).as(ran.text()).isFalse();
        assertThat(Objects.requireNonNull(ran.structured()).path("ran").asBoolean()).as(ran.text()).isTrue();
        assertThat(this.folderTrashed(UUID.fromString(inner))).isFalse();
        assertThat(this.nameOf(note)).isEqualTo("Umbenannt");
        assertThat(this.nameOf(sheet)).isEqualTo(noteName);
    }

    @Test
    @DisplayName("folders_restore of the person's deletion that kept the contents is refused when it would move back "
            + "a document of a module the agent may not touch, and nothing moves")
    void restoreOfKeptContentsNeedsTheirModules() {
        final HttpTestClient.Answer deleted = this.world.member().send("DELETE", this.world.path() + "/folders/"
                + this.world.folderB() + "?mode=KEEP&version=" + this.world.versionB(), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final UUID sheet = this.world.doc("sheetB").id();
        assertThat(this.folderOf(sheet)).isNull();
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), ALL, Map.of(), false));
        final Actor deskOnly = this.rig.connect(this.world, "Nur Desk", AgentMode.ACCEPT_ALL,
                new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(), Optional.empty(),
                        Optional.empty(), modules, false))));
        final ToolOutcome refused = this.call("folders_restore", this.args("folders",
                List.of(this.world.folderB().toString())), deskOnly);
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(refused.text()).doesNotContain(sheet.toString());
        assertThat(this.folderTrashed(this.world.folderB())).isTrue();
        assertThat(this.folderOf(sheet)).isNull();

        this.answer("folders_restore", this.args("folders", List.of(this.world.folderB().toString())));
        assertThat(this.folderOf(sheet)).isEqualTo(this.world.folderB());
    }

    @Test
    @DisplayName("folders_restore of a deletion that kept the contents keeps the name a colleague gave a document "
            + "since, and says so")
    void restoreKeepsAColleaguesRename() {
        final HttpTestClient.Answer deleted = this.world.member().send("DELETE", this.world.path() + "/folders/"
                + this.world.folderB() + "?mode=KEEP&version=" + this.world.versionB(), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final UUID sheet = this.world.doc("sheetB").id();
        final long version = this.world.admin().send("GET", this.world.path() + "/documents/" + sheet, null).tree()
                .path("summary").path("version").asLong();
        final HttpTestClient.Answer renamed = this.world.admin().send("PATCH", this.world.path() + "/documents/"
                + sheet, HttpTestClient.json(Map.of("name", "Harbor", "version", version)));
        assertThat(renamed.status()).as(renamed.body()).isEqualTo(200);

        final JsonNode restored = this.answer("folders_restore", this.args("folders",
                List.of(this.world.folderB().toString())));
        assertThat(this.folderOf(sheet)).isEqualTo(this.world.folderB());
        assertThat(this.nameOf(sheet)).as("the colleague's rename stays").isEqualTo("Harbor");
        assertThat(restored.path("kept").toString()).as(restored.toString()).contains(sheet.toString())
                .contains("Harbor");
    }

    @Test
    @DisplayName("folders_restore names only what the agent reaches of what changed since the deletion, and counts "
            + "the rest without a name")
    void restoreNamesOnlyWhatTheAgentReaches() {
        final String base = this.answer("folder_create", this.args("name", "Basis")).path("folder").asString();
        final String away = this.answer("folder_create", this.args("name", "Abseits")).path("folder").asString();
        final String outer = this.answer("folder_create", this.args("name", "Außen", "parent", base)).path("folder")
                .asString();
        final String mine = this.answer("folder_create", this.args("name", "Meins", "parent", outer)).path("folder")
                .asString();
        final String other = this.answer("folder_create", this.args("name", "Fremd", "parent", outer))
                .path("folder").asString();
        final HttpTestClient.Answer deleted = this.world.member().send("DELETE", this.world.path() + "/folders/"
                + outer + "?mode=KEEP&version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        // Since the deletion the admin renames one child where it is, and renames the other and moves it to a
        // folder the agent does not reach; the person who connected the agent sees both.
        final Map<String, Map<String, Object>> changes = Map.of(
                mine, Map.of("name", "Meins neu"),
                other, Map.of("name", "Fremd neu", "parent", away));
        for (final Map.Entry<String, Map<String, Object>> change : changes.entrySet()) {
            final long version = this.jdbc.sql("select version from folder where id = ?")
                    .param(UUID.fromString(change.getKey())).query(Long.class).single();
            final Map<String, Object> body = new LinkedHashMap<>(change.getValue());
            body.put("version", version);
            final HttpTestClient.Answer changed = this.world.admin().send("PATCH", this.world.path() + "/folders/"
                    + change.getKey(), HttpTestClient.json(body));
            assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        }
        final Actor limited = this.rig.connect(this.world, "Nur Basis", AgentMode.ACCEPT_ALL,
                this.grant(ALL, false, Optional.of(List.of(base))));

        final ToolOutcome restored = this.call("folders_restore", this.args("folders", List.of(outer)), limited);
        assertThat(restored.error()).as(restored.text()).isFalse();
        final JsonNode answer = Objects.requireNonNull(restored.structured());
        assertThat(this.parentOf(UUID.fromString(mine))).isEqualTo(UUID.fromString(outer));
        assertThat(this.parentOf(UUID.fromString(other))).isEqualTo(UUID.fromString(away));
        assertThat(answer.toString()).as("the folder outside the agent's reach is not named").contains(mine)
                .contains("Meins neu").doesNotContain(other).doesNotContain("Fremd neu");
        assertThat(answer.path("stayedElsewhere").isMissingNode())
                .as("what lies outside the agent's reach is not told apart, %s", answer).isTrue();
        assertThat(answer.path("notListed").asInt()).as(answer.toString()).isEqualTo(1);
    }

    @Test
    @DisplayName("trashing and restoring a folder costs the agent's write budget what the folder holds, not one")
    void folderWorkCountsItsContents() {
        final int limit = this.settings.agents().writesPerHour();
        final String b = this.world.folderB().toString();
        // B and its two documents are three changes; two are left.
        assertThat(this.budgets.takeWrites(this.connection(), limit - 2)).isEmpty();
        this.refused("folders_trash", this.args("folders", List.of(b)), "changes");
        assertThat(this.folderTrashed(this.world.folderB())).isFalse();

        final Actor fresh = this.rig.connect(this.world, "Frisch", AgentMode.ACCEPT_ALL, this.grant(ALL, false));
        final ToolOutcome trashed = this.call("folders_trash", this.args("folders", List.of(b)), fresh);
        assertThat(trashed.error()).as(trashed.text()).isFalse();
        // Three went with the trash; with two left, bringing the three back does not fit.
        assertThat(this.budgets.takeWrites(Objects.requireNonNull(fresh.agent()).connectionId(), limit - 5))
                .isEmpty();
        final ToolOutcome restored = this.call("folders_restore", this.args("folders", List.of(b)), fresh);
        assertThat(restored.error()).as(restored.text()).isTrue();
        assertThat(restored.text()).contains("changes");
        assertThat(this.folderTrashed(this.world.folderB())).isTrue();
    }

    @Test
    @DisplayName("folders_trash of a folder holding a document hidden from the agent is refused without naming it")
    void folderTrashHidesWhatItMayNotRead() {
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), ALL, Map.of(), false));
        final Actor deskOnly = this.rig.connect(this.world, "Nur Desk", AgentMode.ACCEPT_ALL,
                new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(), Optional.empty(),
                        Optional.empty(), modules, false))));
        final ToolOutcome refused = this.call("folders_trash", this.args("folders",
                List.of(this.world.folderB().toString())), deskOnly);
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(refused.text()).doesNotContain(this.world.doc("sheetB").id().toString()).contains("hidden");
        assertThat(this.folderTrashed(this.world.folderB())).isFalse();
    }

    @Test
    @DisplayName("two documents of one name moved into one folder as suggestions are refused up front")
    void suggestedMoveRefusesTwoOfOneName() {
        final UUID a = this.world.doc("noteA").id();
        final UUID b = this.world.doc("noteB").id();
        this.answer("document_rename", this.args("document", a.toString(), "name", "Gleich"));
        this.answer("document_rename", this.args("document", b.toString(), "name", "Gleich"));
        final long before = this.suggestions();
        this.refused("documents_move", this.args("documents", List.of(a.toString(), b.toString()), "folder", "top",
                "suggest", true), "is taken");
        assertThat(this.suggestions()).isEqualTo(before);
    }

    @Test
    @DisplayName("restoring another person's deletion is refused with the tool's own sentence")
    void restoreOfAnotherPersonsDeletion() {
        final UUID top = this.world.doc("noteTop").id();
        final HttpTestClient.Answer deleted = this.world.admin().send("POST", this.world.path()
                + "/entries/deletions", HttpTestClient.json(Map.of("entries", List.of(Map.of("entry", "document", "id",
                top.toString(), "version", 0)))));
        assertThat(deleted.status()).as(deleted.body()).isBetween(200, 204);
        final ToolOutcome refused = this.call("documents_restore", this.args("documents", List.of(top.toString())),
                this.agent);
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(refused.text()).doesNotContain("has no deletion");
        assertThat(this.trashed(top.toString())).isTrue();
        assertThat(this.budgets.takeWrites(this.connection(), this.settings.agents().writesPerHour()))
                .as("a refused restore spends nothing").isEmpty();
    }

    /**
     * Undoes everything the agent under test did, as its person does on the Agents page.
     */
    private void undoAll() {
        final RevertScope scope = new RevertScope(Objects.requireNonNull(this.agent.agent()).connectionId(),
                RevertWindow.ALL, null);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.world.person()), scope);
        this.reverts.run(Actor.of(this.world.person()), scope, preview.token());
    }

    /**
     * Reads the names of the listed folders, in order.
     *
     * @param read the answer of {@code folders_read}
     * @return the names
     */
    @NotNull
    private static List<String> names(@NotNull final JsonNode read) {
        final List<String> names = new ArrayList<>();
        read.path("folders").forEach(folder -> names.add(folder.path("name").asString()));
        return names;
    }

    /**
     * Reads where every document of the project is and what it is called, outside the trash.
     *
     * @return the folder of each document by id and name
     */
    @NotNull
    private Map<String, UUID> places() {
        final Map<String, UUID> places = new LinkedHashMap<>();
        this.jdbc.sql("select id, name, folder_id from document where project_id = ? order by id")
                .param(this.world.project()).query((row, number) -> {
                    places.put(row.getObject(1, UUID.class) + " " + row.getString(2), row.getObject(3, UUID.class));
                    return null;
                }).list();
        return places;
    }

    /**
     * Reads a document's folder.
     *
     * @param document the document
     * @return the folder, or {@code null} at the top level
     */
    @Nullable
    private UUID folderOf(@NotNull final UUID document) {
        return this.jdbc.sql("select folder_id from document where id = ?").param(document)
                .query((row, number) -> Optional.ofNullable(row.getObject(1, UUID.class))).single().orElse(null);
    }

    /**
     * Reads a folder's parent.
     *
     * @param folder the folder
     * @return the parent, or {@code null} at the top level
     */
    @Nullable
    private UUID parentOf(@NotNull final UUID folder) {
        return this.jdbc.sql("select parent_id from folder where id = ?").param(folder)
                .query((row, number) -> Optional.ofNullable(row.getObject(1, UUID.class))).single().orElse(null);
    }

    /**
     * Reads which agent connection changed a document last.
     *
     * @param document the document
     * @return the connection, or {@code null} if a person changed it last
     */
    @Nullable
    private UUID changedBy(@NotNull final UUID document) {
        return this.jdbc.sql("select agent_connection_id from document where id = ?").param(document)
                .query((row, number) -> Optional.ofNullable(row.getObject(1, UUID.class))).single().orElse(null);
    }

    /**
     * Returns the connection of the agent under test.
     *
     * @return its id
     */
    @NotNull
    private UUID connection() {
        return Objects.requireNonNull(this.agent.agent()).connectionId();
    }

    /**
     * Reads a document's name.
     *
     * @param document the document
     * @return the name
     */
    @NotNull
    private String nameOf(@NotNull final UUID document) {
        return this.jdbc.sql("select name from document where id = ?").param(document).query(String.class).single();
    }

    /**
     * Tells whether a document is in the trash rather than in the project.
     *
     * @param document the document
     * @return {@code true} if it is not in the project
     */
    private boolean trashed(@NotNull final String document) {
        return this.jdbc.sql("select count(*) from document where id = ?").param(UUID.fromString(document))
                .query(Long.class).single() == 0;
    }

    /**
     * Tells whether a folder is in the trash rather than in the project.
     *
     * @param folder the folder
     * @return {@code true} if it is not in the project
     */
    private boolean folderTrashed(@NotNull final UUID folder) {
        return this.jdbc.sql("select count(*) from folder where id = ?").param(folder).query(Long.class).single() == 0;
    }

    /**
     * Counts the project's folders of a name.
     *
     * @param name the name
     * @return how many there are
     */
    private long folders(@NotNull final String name) {
        return this.jdbc.sql("select count(*) from folder where project_id = ? and name = ?")
                .params(this.world.project(), name).query(Long.class).single();
    }

    /**
     * Counts the suggestions of the project.
     *
     * @return how many there are
     */
    private long suggestions() {
        return this.jdbc.sql("select count(*) from suggestion where project_id = ?").param(this.world.project())
                .query(Long.class).single();
    }

    /**
     * Finds the one document of a name in the project.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    private UUID documentNamed(@NotNull final String name) {
        return this.jdbc.sql("select id from document where project_id = ? and name = ?")
                .param(this.world.project()).param(name).query(UUID.class).single();
    }

    /**
     * Creates a note as the project's administrator.
     *
     * @param name   its name
     * @param folder its folder
     */
    private void create(@NotNull final String name, @NotNull final UUID folder) {
        final HttpTestClient.Answer created = this.world.admin().send("POST", this.world.path() + "/documents",
                HttpTestClient.json(Map.of("module", DeskFixture.ID, "type", "note", "name", name, "folder",
                        folder.toString())));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    /**
     * Reads the rows of the project's translation table, as its editor loads them.
     *
     * @return the rows
     */
    @NotNull
    private JsonNode entries() {
        final JsonNode listed = this.world.admin().send("GET", this.world.path() + "/documents", null).tree();
        for (final JsonNode document : listed) {
            if ("core.translation".equals(document.path("module").asString())) {
                return this.world.admin().send("GET", this.world.path() + "/documents/"
                        + document.path("id").asString(), null).tree().path("content").path("entries");
            }
        }
        throw new AssertionError("no translation table: " + listed);
    }

    /**
     * Tells for each row a document owns in the translation table whether it is set aside as trashed.
     *
     * @param owner the owning document
     * @return one mark per owned row
     */
    @NotNull
    private List<Boolean> aside(@NotNull final String owner) {
        final List<Boolean> marks = new ArrayList<>();
        for (final JsonNode entry : this.entries()) {
            final JsonNode by = entry.path("owner");
            if (owner.equals(by.path("document").asString(""))) {
                marks.add(by.has("aside"));
            }
        }
        return marks;
    }

    /**
     * Builds a grant that reaches the fixtures and the core modules with the given actions.
     *
     * @param actions the actions
     * @param suggest whether every module's changes wait for review
     * @return the grant
     */
    @NotNull
    private ConnectionGrant grant(@NotNull final List<Action> actions, final boolean suggest) {
        return this.grant(actions, suggest, Optional.empty());
    }

    /**
     * Builds a grant that reaches the fixtures and the core modules with the given actions, in some folders only.
     *
     * @param actions the actions
     * @param suggest whether every module's changes wait for review
     * @param folders the folders the grant is limited to, or empty for the whole project
     * @return the grant
     */
    @NotNull
    private ConnectionGrant grant(@NotNull final List<Action> actions,
                                  final boolean suggest,
                                  @NotNull final Optional<List<String>> folders) {
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), actions, Map.of(), suggest));
        modules.put(ContributorFixture.ID, new ModuleGrant(List.of(), actions, Map.of(), suggest));
        for (final String module : CORE) {
            modules.put(module, new ModuleGrant(List.of(), actions, Map.of(), suggest));
        }
        return new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(), folders,
                Optional.empty(), modules, false)));
    }

    /**
     * Builds a tool's arguments in the project.
     *
     * @param pairs names and values, alternating
     * @return the arguments
     */
    @NotNull
    private Map<String, Object> args(@NotNull final Object... pairs) {
        final Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("project", this.world.project().toString());
        for (int index = 0; index < pairs.length; index += 2) {
            arguments.put((String) pairs[index], pairs[index + 1]);
        }
        return arguments;
    }

    /**
     * Calls a tool as the agent under test and returns its result, which must not be an error.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @return the structured result
     */
    @NotNull
    private JsonNode answer(@NotNull final String name, @NotNull final Map<String, Object> arguments) {
        final ToolOutcome outcome = this.call(name, arguments, this.agent);
        assertThat(outcome.error()).as(name + ": " + outcome.text()).isFalse();
        return Objects.requireNonNull(outcome.structured());
    }

    /**
     * Calls a tool as the agent under test and checks that it is refused.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @param says      a part of the refusal, or {@code null} to check only that it is refused
     */
    private void refused(@NotNull final String name,
                         @NotNull final Map<String, Object> arguments,
                         @Nullable final String says) {
        final ToolOutcome outcome = this.call(name, arguments, this.agent);
        assertThat(outcome.error()).as(name + ": " + outcome.text()).isTrue();
        if (says != null) {
            assertThat(outcome.text()).contains(says);
        }
    }

    /**
     * Calls a tool as the endpoint does.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @param actor     the agent
     * @return the outcome
     */
    @NotNull
    private ToolOutcome call(@NotNull final String name,
                             @NotNull final Map<String, Object> arguments,
                             @NotNull final Actor actor) {
        return this.dispatcher.call(actor, name, JSON.valueToTree(arguments), () -> false);
    }

    /**
     * Makes a one-pixel PNG.
     *
     * @return its bytes
     */
    @NotNull
    private static byte[] png() {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), "png", out);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return out.toByteArray();
    }
}
