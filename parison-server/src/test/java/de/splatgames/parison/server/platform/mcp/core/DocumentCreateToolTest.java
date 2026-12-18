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

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.problem.service.ProblemChecks;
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
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.service.RuleService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jetbrains.annotations.NotNull;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tools that let an agent build content run through the dispatcher as an agent calls them, on a running
 * server: {@code document_create}, {@code document_template_read} and {@code document_texts_change}, with the
 * Translation module's {@code document_texts_read}.
 *
 * <p>Every failure path checks that nothing was written: no document, no translation row, no link, no suggestion and
 * no history. The scenario test is a whole run of an agent: two characters, their names, a dialog between them with a
 * line and an answer, the texts in two languages, and no text left empty.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class DocumentCreateToolTest {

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
     * The core modules the agent's grant reaches besides the fixture.
     */
    @NotNull
    private static final List<String> CORE = List.of("core.translation", "core.map", "core.world", "core.npc",
            "core.dialog", "core.cutscene", "core.story");

    /**
     * How many fresh projects the race of two first texts runs in; each round is one chance for the race to show.
     */
    private static final int RACE_ROUNDS = 6;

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
     * Writes settings and counts documents.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Runs tools as the endpoint does.
     */
    @Autowired
    private ToolDispatcher dispatcher;

    /**
     * Runs the problem checks, for waiting until they settled.
     */
    @Autowired
    private ProblemChecks checks;

    /**
     * Builds the project and connects agents.
     */
    private ContentRig rig;

    /**
     * The project.
     */
    private ContentRig.World world;

    /**
     * The agent under test, with every action on every module.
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
        final Path directory = Path.of("target", "create-modules-" + System.getProperty("parison.test.fork", "1"));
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
     * Sets up the project and connects the agent with every action on the fixture and the core modules.
     */
    @BeforeEach
    void setUp() {
        this.rig = new ContentRig(this.port, this.users, this.rules, this.connections, this.jdbc);
        this.world = this.rig.world("EDITOR");
        this.agent = this.rig.connect(this.world, "Autorin", AgentMode.ACCEPT_ALL,
                this.grant(List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE)));
    }

    @Test
    @DisplayName("a document created with content in a folder is stored, read back, and in the agent's history")
    void createsWithContent() {
        final JsonNode created = this.answer("document_create", this.args("module", DeskFixture.ID, "type", "note",
                "name", "Harbor", "folder", this.world.folderA().toString(), "content",
                Map.of("title", "Harbor of Sonnenbach", "text", "Gulls")));
        assertThat(created.path("stored").asInt()).isEqualTo(1);
        final String id = created.path("document").asString();
        assertThat(id).isNotBlank();

        final JsonNode read = this.answer("document_read", this.args("document", id, "path", "/title"));
        assertThat(read.path("value").asString()).isEqualTo("Harbor of Sonnenbach");
        final JsonNode history = this.answer("document_history_read", this.args("document", id, "mine", true));
        assertThat(history.path("changes").size()).as(history.toString()).isPositive();
        assertThat(history.path("changes").get(0).path("user").path("agent").isObject()).isTrue();
        assertThat(this.count("Harbor")).isEqualTo(1);
    }

    @Test
    @DisplayName("a document created without content starts from the type's empty content, which the template shows")
    void createsEmpty() {
        final JsonNode template = this.answer("document_template_read", this.args("module", DeskFixture.ID, "type",
                "note"));
        assertThat(template.path("content").isObject()).isTrue();
        final JsonNode created = this.answer("document_create", this.args("module", DeskFixture.ID, "type", "note",
                "name", "Blank"));
        final JsonNode read = this.answer("document_read", this.args("document",
                created.path("document").asString()));
        assertThat(read.toString()).contains("title");
        assertThat(created.path("folder").asString()).isEqualTo("top");
    }

    @Test
    @DisplayName("an agent without the right to add documents of the module is refused, and nothing is created")
    void refusesWithoutAdd() {
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), List.of(Action.READ, Action.CHANGE), Map.of(), false));
        modules.put(ContributorFixture.ID, new ModuleGrant(List.of(), List.of(Action.READ, Action.ADD), Map.of(),
                false));
        final Actor reader = this.rig.connect(this.world, "Leser", AgentMode.ACCEPT_ALL, new ConnectionGrant(List.of(
                new ProjectGrant(this.world.project().toString(), Optional.empty(), Optional.empty(), modules,
                        false))));
        final ToolOutcome refused = this.call("document_create", this.args("module", DeskFixture.ID, "type", "note",
                "name", "Forbidden"), reader);
        assertThat(refused.error()).isTrue();
        assertThat(refused.text()).contains("may not add");
        assertThat(this.count("Forbidden")).isZero();
    }

    @Test
    @DisplayName("a folder outside the person's access is refused, and nothing is created")
    void refusesHiddenFolder() {
        this.rig.hide(this.world, this.world.folderB(), this.world.versionB());
        final ToolOutcome refused = this.call("document_create", this.args("module", DeskFixture.ID, "type", "note",
                "name", "Hidden", "folder", this.world.folderB().toString()));
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(this.count("Hidden")).isZero();
        final ToolOutcome unknown = this.call("document_create", this.args("module", DeskFixture.ID, "type", "note",
                "name", "Hidden", "folder", UUID.randomUUID().toString()));
        assertThat(unknown.error()).isTrue();
        assertThat(this.count("Hidden")).isZero();
        final ContentRig.World other = this.rig.world("EDITOR");
        final ToolOutcome foreign = this.call("document_create", this.args("module", DeskFixture.ID, "type", "note",
                "name", "Hidden", "folder", other.folderA().toString()));
        assertThat(foreign.error()).as("a folder of another project").isTrue();
        assertThat(this.count("Hidden")).isZero();
        assertThat(this.jdbc.sql("select count(*) from document where project_id = ? and name = ?")
                .params(other.project(), "Hidden").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("a module the project does not use, an unknown type and a type kept to its module's tools are refused")
    void refusesModuleAndType() {
        final ToolOutcome unused = this.call("document_create", this.args("module", "core.cutscene", "type", "scene",
                "name", "Opening"));
        assertThat(unused.error()).isTrue();
        assertThat(unused.text()).contains("enable it first");
        final ToolOutcome unknown = this.call("document_create", this.args("module", DeskFixture.ID, "type",
                "poster", "name", "Poster"));
        assertThat(unknown.error()).isTrue();
        final ToolOutcome kept = this.call("document_create", this.args("module", DeskFixture.ID, "type", "ledger",
                "name", "Ledger"));
        assertThat(kept.error()).isTrue();
        assertThat(kept.text()).contains("only through that module's own tools");
        assertThat(this.count("Opening") + this.count("Poster") + this.count("Ledger")).isZero();
    }

    @Test
    @DisplayName("content that does not fit the type's data model is refused, and nothing is created")
    void refusesInvalidContent() {
        final ToolOutcome wrong = this.call("document_create", this.args("module", DeskFixture.ID, "type", "note",
                "name", "Broken", "content", Map.of("title", 42)));
        assertThat(wrong.error()).as(wrong.text()).isTrue();
        final ToolOutcome notObject = this.call("document_create", this.args("module", DeskFixture.ID, "type",
                "note", "name", "Broken", "content", List.of(1, 2)));
        assertThat(notObject.error()).isTrue();
        assertThat(this.count("Broken")).isZero();
    }

    @Test
    @DisplayName("a name taken in the folder is refused, and the first document stays the only one")
    void refusesTakenName() {
        this.answer("document_create", this.args("module", DeskFixture.ID, "type", "note", "name", "Twice"));
        final ToolOutcome again = this.call("document_create", this.args("module", DeskFixture.ID, "type", "note",
                "name", "Twice"));
        assertThat(again.error()).as(again.text()).isTrue();
        assertThat(again.text()).contains("Twice");
        assertThat(this.count("Twice") + this.count("twice") + this.count("Twice 2")).isEqualTo(1);
    }

    @Test
    @DisplayName("a type allowed once per project is created at most once")
    void onePerProject() {
        this.enable("core.translation", "core.map", "core.world");
        final ToolOutcome first = this.call("document_create", this.args("module", "core.world", "type", "world",
                "name", "World one"));
        final ToolOutcome second = this.call("document_create", this.args("module", "core.world", "type", "world",
                "name", "World two"));
        assertThat(first.error()).as("the first world is made: " + first.text()).isFalse();
        assertThat(second.error()).as("the second world is refused").isTrue();
        assertThat(this.count("World one")).isEqualTo(1);
        assertThat(this.count("World two")).isZero();
        assertThat(this.jdbc.sql("select count(*) from document where project_id = ? and module_id = ? "
                        + "and type_name = ?").params(this.world.project(), "core.world", "world").query(Long.class)
                .single()).as(first.text()).isEqualTo(1L);
    }

    @Test
    @DisplayName("a creation the agent asks to suggest waits for review and is not a document yet")
    void suggestsCreation() {
        final JsonNode suggested = this.answer("document_create", this.args("module", DeskFixture.ID, "type", "note",
                "name", "Proposal", "suggest", true));
        assertThat(suggested.path("suggested").asInt()).isEqualTo(1);
        assertThat(suggested.path("stored").asInt()).isZero();
        assertThat(suggested.has("document")).as("a suggestion has no document yet").isFalse();
        assertThat(this.count("Proposal")).isZero();
        assertThat(this.answer("suggestions_read", this.args()).path("suggestions").size()).isEqualTo(1);
    }

    @Test
    @DisplayName("documents whose texts live in translation tables exist only where the Translation module is on")
    void textsNeedTranslation() {
        this.enable("core.map", "core.world");
        final HttpTestClient.Answer npc = this.world.admin().send("PUT", this.world.path() + "/modules/core.npc",
                null);
        assertThat(npc.status()).as(npc.body()).isEqualTo(409);
        assertThat(npc.body()).contains("core.translation");
        final ToolOutcome refused = this.call("document_create", this.args("module", "core.npc", "type",
                "character", "name", "Mira"));
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(refused.text()).contains("core.npc");
        assertThat(this.count("Mira")).isZero();
    }

    @Test
    @DisplayName("an agent creates two characters, names them, writes a dialog between them in two languages, and no "
            + "text stays empty")
    void scenario() {
        this.enable("core.translation", "core.map", "core.world", "core.npc", "core.dialog");
        final HttpTestClient.Answer languages = this.world.admin().send("PUT", this.world.path() + "/languages",
                HttpTestClient.json(Map.of("source", "en", "languages", List.of("en", "de"), "version",
                        this.languageVersion())));
        assertThat(languages.status()).as(languages.body()).isEqualTo(200);

        final ToolOutcome withContent = this.call("document_create", this.args("module", "core.npc", "type",
                "character", "name", "Mira", "content", Map.of()));
        assertThat(withContent.error()).as("a type the module makes takes no content").isTrue();
        final String mira = this.answer("document_create", this.args("module", "core.npc", "type", "character",
                "name", "Mira")).path("document").asString();
        final String tomas = this.answer("document_create", this.args("module", "core.npc", "type", "character",
                "name", "Tomas")).path("document").asString();
        final ToolOutcome bothFirst = this.call("document_texts_change", this.args("changes", List.of(
                this.change(mira, "name", "Mira"), this.change(tomas, "name", "Tomas"))));
        assertThat(bothFirst.error()).as("the first texts of a module would make two tables").isTrue();
        assertThat(bothFirst.text()).contains("Write one text first", "Nothing was changed");
        this.answer("document_texts_change", this.args("changes", List.of(this.change(mira, "name", "Mira"))));
        this.answer("document_texts_change", this.args("changes", List.of(this.change(tomas, "name", "Tomas"))));

        final ObjectNode content = (ObjectNode) this.answer("document_template_read", this.args("module",
                "core.dialog", "type", "dialog")).path("content").deepCopy();
        final ArrayNode cast = content.putArray("cast");
        cast.addObject().put("id", "mira").putObject("who").putObject("character").put("document", mira);
        cast.addObject().put("id", "tomas").putObject("who").putObject("character").put("document", tomas);
        final ArrayNode nodes = content.putArray("nodes");
        nodes.addObject().put("id", "hello").put("kind", "line").putObject("line").put("speaker", "mira");
        final ObjectNode ask = nodes.addObject().put("id", "ask").put("kind", "choice");
        ask.putObject("choice").putArray("answers").addObject().put("id", "yes");
        final String dialog = this.answer("document_create", this.args("module", "core.dialog", "type", "dialog",
                "name", "At the harbor", "content", content)).path("document").asString();

        this.answer("document_texts_change", this.args("changes", List.of(
                this.change(dialog, "n.hello", "Welcome to the harbor."))));
        final JsonNode written = this.answer("document_texts_change", this.args("changes", List.of(
                this.change(dialog, "n.ask.a.yes", "Gladly."), this.change(mira, "description", "A sailor."))));
        assertThat(written.path("stored").asInt()).isPositive();
        final ToolOutcome stale = this.call("document_texts_change", this.args("changes", List.of(Map.of(
                "document", dialog, "slot", "n.hello", "from", "Something else", "text", "Overwritten"))));
        assertThat(stale.error()).as("a text that moved on is not overwritten").isTrue();

        for (final String document : List.of(mira, tomas, dialog)) {
            final JsonNode rows = this.answer("translation__document_texts_read", this.args("document", document,
                    "languages", List.of("de")));
            assertThat(rows.path("texts").size()).as(rows.toString()).isPositive();
            for (final JsonNode row : rows.path("texts")) {
                final String source = row.path("source").asString();
                this.answer("translation__translations_add", this.args("table", row.path("table").asString(),
                        "items", List.of(Map.of("entry", row.path("entry").asString(), "language", "de", "source",
                                source, "text", "de: " + source))));
            }
        }
        final JsonNode dialogRows = this.answer("translation__document_texts_read", this.args("document", dialog,
                "languages", List.of("de")));
        assertThat(dialogRows.toString()).contains("Welcome to the harbor.", "de: Gladly.", "n.ask.a.yes");

        final JsonNode problems = this.settledProblems();
        assertThat(problems.toString()).doesNotContain("text-empty");
        assertThat(this.answer("document_history_read", this.args("document", mira, "mine", true))
                .path("changes").size()).as("the creation is the agent's").isPositive();
    }

    @Test
    @DisplayName("an agent builds a dialog node by node, writes its texts, moves and removes nodes, and the check "
            + "finds nothing broken")
    void dialogNodes() {
        this.enable("core.translation", "core.map", "core.world", "core.npc", "core.dialog");
        final HttpTestClient.Answer languages = this.world.admin().send("PUT", this.world.path() + "/languages",
                HttpTestClient.json(Map.of("source", "en", "languages", List.of("en"), "version",
                        this.languageVersion())));
        assertThat(languages.status()).as(languages.body()).isEqualTo(200);
        final String mira = this.answer("document_create", this.args("module", "core.npc", "type", "character",
                "name", "Mira")).path("document").asString();
        this.answer("document_texts_change", this.args("changes", List.of(this.change(mira, "name", "Mira"))));
        this.answer("document_texts_change", this.args("changes", List.of(this.change(mira, "description",
                "A guard."))));
        final ObjectNode content = (ObjectNode) this.answer("document_template_read", this.args("module",
                "core.dialog", "type", "dialog")).path("content").deepCopy();
        content.putArray("cast").addObject().put("id", "mira").putObject("who").putObject("character")
                .put("document", mira);
        final String dialog = this.answer("document_create", this.args("module", "core.dialog", "type", "dialog",
                "name", "At the gate", "content", content)).path("document").asString();

        final JsonNode empty = this.answer("dialog__dialog_read", this.args("dialog", dialog));
        assertThat(empty.path("nodes").size()).isZero();
        final JsonNode added = this.answer("dialog__nodes_add", this.args("dialog", dialog, "version",
                empty.path("version").asString(), "parts", List.of(
                        Map.of("kind", "line", "id", "hello", "speaker", "mira"),
                        Map.of("kind", "choice", "id", "ask", "answers", List.of("yes", "no")),
                        Map.of("kind", "line", "id", "glad", "speaker", "mira", "in", Map.of("node", "ask",
                                "outcome", "yes")),
                        Map.of("kind", "end", "id", "bye", "in", Map.of("node", "ask", "outcome", "no")),
                        Map.of("kind", "answer", "id", "later", "choice", "ask"),
                        Map.of("kind", "jump", "id", "again", "target", "hello", "in", Map.of("node", "ask",
                                "outcome", "later")))));
        assertThat(added.path("nodes").asInt()).isEqualTo(5);
        final Map<String, String> ids = idsOf(added);
        assertThat(ids).as("every part named in the call got an id of its own").containsOnlyKeys("hello", "ask",
                "glad", "bye", "later", "again");
        assertThat(ids.values()).doesNotContainAnyElementsOf(ids.keySet());
        final List<Map<String, Object>> texts = new ArrayList<>();
        for (final JsonNode part : added.path("added")) {
            for (final JsonNode slot : part.path("slots")) {
                texts.add(this.change(dialog, slot.asString(), "Words for " + slot.asString()));
            }
        }
        final String ask = ids.get("ask");
        assertThat(texts).extracting(text -> text.get("slot")).contains("n." + ids.get("hello"),
                "n." + ask + ".a.yes", "n." + ask + ".a.no", "n." + ask + ".a." + ids.get("later"),
                "n." + ids.get("glad"));
        this.answer("document_texts_change", this.args("changes", texts.subList(0, 1)));
        this.answer("document_texts_change", this.args("changes", texts.subList(1, texts.size())));

        final JsonNode read = this.answer("dialog__dialog_read", this.args("dialog", dialog));
        assertThat(read.path("key").asString()).isEqualTo("at_the_gate");
        final ToolOutcome lost = this.call("dialog__nodes_remove", this.args("dialog", dialog, "version",
                read.path("version").asString(), "parts", List.of(Map.of("id", ids.get("hello")))));
        assertThat(lost.error()).as(lost.text()).isTrue();
        assertThat(lost.text()).contains("which this change removes");
        final JsonNode moved = this.answer("dialog__nodes_move", this.args("dialog", dialog, "version",
                read.path("version").asString(), "moves", List.of(Map.of("id", ids.get("later"), "choice", ask,
                        "first", true))));
        final ToolOutcome stale = this.call("dialog__nodes_move", this.args("dialog", dialog, "version",
                read.path("version").asString(), "moves", List.of(Map.of("id", ids.get("bye"), "first", true))));
        assertThat(stale.error()).as("a version read before the last change is refused").isTrue();
        final JsonNode removed = this.answer("dialog__nodes_remove", this.args("dialog", dialog, "version",
                moved.path("version").asString(), "parts", List.of(Map.of("id", "no", "choice", ask))));
        assertThat(removed.path("removed").toString()).contains(ids.get("bye"));

        final Actor suggester = this.rig.connect(this.world, "Lektor", AgentMode.SUGGEST_FIRST,
                this.grant(List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE)));
        final ToolOutcome suggested = this.call("dialog__nodes_add", this.args("dialog", dialog, "version",
                removed.path("version").asString(), "parts", List.of(Map.of("kind", "end"))), suggester);
        assertThat(suggested.error()).as(suggested.text()).isFalse();
        assertThat(this.answer("dialog__dialog_read", this.args("dialog", dialog)).path("nodes").size())
                .as("a suggestion adds nothing yet").isEqualTo(4);
        final ToolOutcome waiting = this.call("suggestions_read", this.args(), suggester);
        assertThat(waiting.error()).as(waiting.text()).isFalse();
        assertThat(Objects.requireNonNull(waiting.structured()).path("suggestions").size())
                .as("the agent's change waits as a suggestion").isPositive();

        final String problems = this.settledProblems().toString();
        for (final String code : List.of("too-many-nodes", "answer-twice", "too-many-answers", "too-deep",
                "no-place", "jump-nowhere", "node-unreadable", "speaker-missing", "text-empty")) {
            assertThat(problems).as(code).doesNotContain(code);
        }
        assertThat(this.answer("document_history_read", this.args("document", dialog, "mine", true))
                .path("changes").size()).as("the node changes are the agent's").isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("a person's undo of an agent's node removal brings back the nodes, those inside included, and "
            + "their words")
    void dialogUndoBringsBackNodesAndTexts() {
        this.enableTexts();
        final HttpTestClient.Answer languages = this.world.admin().send("PUT", this.world.path() + "/languages",
                HttpTestClient.json(Map.of("source", "en", "languages", List.of("en"), "version",
                        this.languageVersion())));
        assertThat(languages.status()).as(languages.body()).isEqualTo(200);
        final String mira = this.character("Mira");
        final String dialog = this.dialog(mira);
        this.answer("document_texts_change", this.args("changes", List.of(this.change(dialog, "n.hello",
                "Halt."))));
        final JsonNode empty = this.answer("dialog__dialog_read", this.args("dialog", dialog));
        final JsonNode added = this.answer("dialog__nodes_add", this.args("dialog", dialog, "version",
                empty.path("version").asString(), "parts", List.of(
                        Map.of("kind", "choice", "id", "ask", "answers", List.of("yes", "no")),
                        Map.of("kind", "line", "id", "glad", "speaker", "speaker", "in", Map.of("node", "ask",
                                "outcome", "yes")))));
        final Map<String, String> ids = idsOf(added);
        final String ask = ids.get("ask");
        final Map<String, String> words = new LinkedHashMap<>();
        words.put("n." + ask + ".a.yes", "Gladly.");
        words.put("n." + ask + ".a.no", "Not today.");
        words.put("n." + ids.get("glad"), "Then come in.");
        final List<Map<String, Object>> texts = new ArrayList<>();
        words.forEach((slot, text) -> texts.add(this.change(dialog, slot, text)));
        this.answer("document_texts_change", this.args("changes", texts));
        assertThat(this.slotTexts(dialog)).containsAllEntriesOf(words);

        final HttpTestClient.Answer before = this.world.admin().send("GET", this.world.path() + "/documents/"
                + dialog, null);
        assertThat(before.status()).as(before.body()).isEqualTo(200);
        final JsonNode kept = before.tree().get("content").deepCopy();
        final JsonNode read = this.answer("dialog__dialog_read", this.args("dialog", dialog));
        final JsonNode removed = this.answer("dialog__nodes_remove", this.args("dialog", dialog, "version",
                read.path("version").asString(), "parts", List.of(Map.of("id", ask))));
        assertThat(removed.path("removed").toString()).contains(ask, ids.get("glad"));
        assertThat(this.slotTexts(dialog)).as("the removed nodes' words are set aside")
                .containsOnlyKeys("n.hello");

        final HttpTestClient.Answer after = this.world.admin().send("GET", this.world.path() + "/documents/"
                + dialog, null);
        final JsonNode summary = after.tree().get("summary");
        final HttpTestClient.Answer undone = this.world.admin().send("PUT", this.world.path() + "/documents/"
                + dialog + "/content", HttpTestClient.json(Map.of("dataVersion", summary.get("dataVersion")
                .intValue(), "content", kept, "version", summary.get("version").longValue())));
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);

        final JsonNode back = this.answer("dialog__dialog_read", this.args("dialog", dialog));
        assertThat(back.path("nodes").toString()).as("the nodes are back").contains(ask, ids.get("glad"));
        final Map<String, String> restored = this.slotTexts(dialog);
        assertThat(restored).as("the words are back with their nodes").containsAllEntriesOf(words)
                .containsEntry("n.hello", "Halt.");
        assertThat(this.settledProblems().toString()).doesNotContain("text-empty");
    }

    @Test
    @DisplayName("a story point made by an agent goes after every point, as the story's own action places it")
    void pointsKeepTheirOrder() {
        this.enable("core.translation", "core.map", "core.world", "core.npc", "core.story");
        final String first = this.answer("document_create", this.args("module", "core.story", "type", "point",
                "name", "The storm breaks")).path("document").asString();
        final String second = this.answer("document_create", this.args("module", "core.story", "type", "point",
                "name", "The ship sinks")).path("document").asString();
        final String firstRank = this.answer("document_read", this.args("document", first, "path", "/rank"))
                .path("value").asString();
        final String secondRank = this.answer("document_read", this.args("document", second, "path", "/rank"))
                .path("value").asString();
        assertThat(secondRank).as("the second point comes after the first").isGreaterThan(firstRank);
        assertThat(this.answer("document_read", this.args("document", second, "path", "/title")).path("value")
                .asString()).isEqualTo("The ship sinks");
    }

    @Test
    @DisplayName("a story point whose name the story shortens answers the name it is stored under, and that name is "
            + "checked for being free")
    void pointsAnswerTheirStoredName() {
        this.enable("core.translation", "core.map", "core.world", "core.npc", "core.story");
        final String title = "The storm breaks over the harbor while the fleet is still out at sea and nobody "
                + "rings";
        final JsonNode long1 = this.answer("document_create", this.args("module", "core.story", "type", "point",
                "name", title));
        final String stored = this.jdbc.sql("select name from document where id = ?")
                .param(UUID.fromString(long1.path("document").asString())).query(String.class).single();
        assertThat(stored).as("the story cuts a long title for the name").isNotEqualTo(title);
        assertThat(long1.path("name").asString()).isEqualTo(stored);
        assertThat(this.answer("document_read", this.args("document", long1.path("document").asString(), "path",
                "/title")).path("value").asString()).as("the title stays whole").isEqualTo(title);

        final ToolOutcome again = this.call("document_create", this.args("module", "core.story", "type", "point",
                "name", title + " twice"));
        assertThat(again.error()).as("the shortened name is taken: " + again.text()).isTrue();
        assertThat(again.text()).contains(stored, "Nothing was changed");
        assertThat(this.count(stored)).isEqualTo(1);

        final JsonNode spaced = this.answer("document_create", this.args("module", "core.story", "type", "point",
                "name", "The  ship sinks"));
        assertThat(spaced.path("name").asString()).isEqualTo("The ship sinks");
        assertThat(this.count("The ship sinks")).isEqualTo(1);
    }

    @Test
    @DisplayName("an arc is made only by the cast's own action, never by the generic creation, with or without content")
    void arcsAreNotCreatedGenerically() {
        this.enable("core.translation", "core.map", "core.world", "core.npc", "core.story");
        final ToolOutcome empty = this.call("document_create", this.args("module", "core.story", "type", "arc",
                "name", "Mira's arc"));
        assertThat(empty.error()).as(empty.text()).isTrue();
        assertThat(empty.text()).contains("only through that module's own tools");
        final ToolOutcome filled = this.call("document_create", this.args("module", "core.story", "type", "arc",
                "name", "Mira's other arc", "content", Map.of("want", "To leave")));
        assertThat(filled.error()).as(filled.text()).isTrue();
        assertThat(this.count("Mira's arc") + this.count("Mira's other arc")).isZero();
    }

    @Test
    @DisplayName("a text for a slot the document does not have is refused, and no row holds it")
    void textsRefuseUnknownSlots() {
        this.enableTexts();
        final String mira = this.character("Mira");
        final String dialog = this.dialog(mira);
        final ToolOutcome ghost = this.call("document_texts_change", this.args("changes", List.of(
                this.change(dialog, "n.ghost", "Ghost line"))));
        assertThat(ghost.error()).as(ghost.text()).isTrue();
        assertThat(ghost.text()).contains("n.ghost", "Nothing was changed");
        final ToolOutcome nickname = this.call("document_texts_change", this.args("changes", List.of(
                this.change(mira, "nickname", "Ghost name"))));
        assertThat(nickname.error()).as(nickname.text()).isTrue();
        assertThat(this.holding("Ghost line") + this.holding("Ghost name")).isZero();
        assertThat(this.tables()).as("no table was made for nothing").isZero();
    }

    @Test
    @DisplayName("two agents that write the first texts of a module at the same moment make one table, which holds "
            + "both")
    void firstTextsAtOnceMakeOneTable() throws Exception {
        for (int round = 0; round < RACE_ROUNDS; round++) {
            this.world = this.rig.world("EDITOR");
            this.agent = this.rig.connect(this.world, "Autorin" + round, AgentMode.ACCEPT_ALL,
                    this.grant(List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE)));
            final Actor other = this.rig.connect(this.world, "Lektor" + round, AgentMode.ACCEPT_ALL,
                    this.grant(List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE)));
            this.enableTexts();
            final String mira = this.character("Mira");
            final String olaf = this.character("Olaf");
            final CyclicBarrier start = new CyclicBarrier(2);
            final List<Callable<ToolOutcome>> calls = List.of(
                    () -> {
                        start.await();
                        return this.call("document_texts_change", this.args("changes", List.of(this.change(mira,
                                "name", "Mira Vale"))), this.agent);
                    },
                    () -> {
                        start.await();
                        return this.call("document_texts_change", this.args("changes", List.of(this.change(olaf,
                                "name", "Olaf Berg"))), other);
                    });
            try (ExecutorService both = Executors.newFixedThreadPool(2)) {
                for (final Future<ToolOutcome> outcome : both.invokeAll(calls)) {
                    assertThat(outcome.get().error()).as(outcome.get().text()).isFalse();
                }
            }
            assertThat(this.tables()).as("round " + round + ": one table for the module's texts").isEqualTo(1);
            assertThat(this.holding("Mira Vale")).isEqualTo(1);
            assertThat(this.holding("Olaf Berg")).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("an unknown step of a scene and an unknown answer of an existing line are refused, and no row holds "
            + "them")
    void textsRefuseUnknownStepsAndAnswers() {
        this.enable("core.translation", "core.map", "core.world", "core.npc", "core.dialog", "core.cutscene");
        final String mira = this.character("Mira");
        final String dialog = this.dialog(mira);
        final String scene = this.answer("document_create", this.args("module", "core.cutscene", "type", "scene",
                "name", "Opening")).path("document").asString();
        final ToolOutcome step = this.call("document_texts_change", this.args("changes", List.of(
                this.change(scene, "step.nosuch.text", "Ghost step"))));
        assertThat(step.error()).as(step.text()).isTrue();
        assertThat(step.text()).contains("step.nosuch.text", "Nothing was changed");
        final ToolOutcome answer = this.call("document_texts_change", this.args("changes", List.of(
                this.change(dialog, "n.hello.a.nosuch", "Ghost answer"))));
        assertThat(answer.error()).as(answer.text()).isTrue();
        assertThat(answer.text()).contains("n.hello.a.nosuch", "Nothing was changed");
        assertThat(this.holding("Ghost step") + this.holding("Ghost answer")).isZero();
        assertThat(this.tables()).as("no table was made for nothing").isZero();
    }

    @Test
    @DisplayName("a text of a character in the trash is refused, and the trashed character keeps its texts")
    void textsRefuseTrashedCharacters() {
        this.enableTexts();
        final String mira = this.character("Mira");
        this.answer("document_texts_change", this.args("changes", List.of(this.change(mira, "name", "Mira"))));
        final HttpTestClient.Answer read = this.world.admin().send("GET", this.world.path() + "/documents/" + mira,
                null);
        final HttpTestClient.Answer trashed = this.world.admin().send("DELETE", this.world.path() + "/documents/"
                + mira + "?version=" + read.tree().get("summary").get("version").longValue(), null);
        assertThat(trashed.status()).as(trashed.body()).isEqualTo(200);
        final List<String> before = this.tableContents();

        final ToolOutcome renamed = this.call("document_texts_change", this.args("changes", List.of(Map.of(
                "document", mira, "slot", "name", "from", "Mira", "text", "Mara"))));
        assertThat(renamed.error()).as(renamed.text()).isTrue();
        assertThat(renamed.text()).as("the trashed character is out of reach").contains(mira);
        assertThat(this.tableContents()).as("the row keeps its text").isEqualTo(before);
        assertThat(this.holding("Mara")).isZero();
    }

    @Test
    @DisplayName("texts whose document and table would route apart, one stored and one suggested, are refused whole")
    void textsRefuseSplitRouting() {
        this.enableTexts();
        final String mira = this.character("Mira");
        this.answer("document_texts_change", this.args("changes", List.of(this.change(mira, "name", "Mira"))));
        for (final boolean npcSuggests : List.of(false, true)) {
            final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
            final List<Action> all = List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE);
            for (final String module : CORE) {
                modules.put(module, new ModuleGrant(List.of(), all, Map.of(), false));
            }
            modules.put("core.npc", new ModuleGrant(List.of(), all, Map.of(), npcSuggests));
            modules.put("core.translation", new ModuleGrant(List.of(), all, Map.of(), !npcSuggests));
            final Actor split = this.rig.connect(this.world, "Geteilt" + npcSuggests, AgentMode.SUGGEST_PER_AREA,
                    new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(), Optional.empty(),
                            Optional.empty(), modules, false))));
            final String before = this.content(mira);
            final ToolOutcome refused = this.call("document_texts_change", this.args("changes", List.of(
                    this.change(mira, "description", "A sailor."))), split);
            assertThat(refused.error()).as(refused.text()).isTrue();
            assertThat(refused.text()).contains("Nothing was changed");
            assertThat(this.content(mira)).as("the character links no row").isEqualTo(before);
            assertThat(this.holding("A sailor.")).as("no row holds the text").isZero();
            assertThat(this.suggestions()).as("nothing waits for review").isZero();
        }
    }

    @Test
    @DisplayName("a suggested text waits for review and stores nothing; one that would make a table or a link is "
            + "refused")
    void textsSuggest() {
        this.enableTexts();
        final String mira = this.character("Mira");
        final ToolOutcome firstTable = this.call("document_texts_change", this.args("changes", List.of(
                this.change(mira, "name", "Mira")), "suggest", true));
        assertThat(firstTable.error()).as("a suggested first text would make a table: " + firstTable.text())
                .isTrue();
        assertThat(this.tables()).isZero();
        assertThat(this.suggestions()).isZero();

        this.answer("document_texts_change", this.args("changes", List.of(this.change(mira, "name", "Mira"))));
        final String linkedBefore = this.content(mira);
        final ToolOutcome link = this.call("document_texts_change", this.args("changes", List.of(
                this.change(mira, "description", "A sailor.")), "suggest", true));
        assertThat(link.error()).as("a suggested row and its link could be accepted apart: " + link.text())
                .isTrue();
        assertThat(this.content(mira)).isEqualTo(linkedBefore);
        assertThat(this.holding("A sailor.")).isZero();
        assertThat(this.suggestions()).isZero();

        final JsonNode suggested = this.answer("document_texts_change", this.args("changes", List.of(Map.of(
                "document", mira, "slot", "name", "from", "Mira", "text", "Mira Vale")), "suggest", true));
        assertThat(suggested.path("stored").asInt()).isZero();
        assertThat(suggested.path("suggested").asInt()).isPositive();
        assertThat(this.holding("Mira Vale")).as("a suggestion stores nothing").isZero();
        assertThat(this.suggestions()).isPositive();
    }

    @Test
    @DisplayName("a slot named twice in one call is refused up front, and nothing is written")
    void textsRefuseDuplicates() {
        this.enableTexts();
        final String mira = this.character("Mira");
        final ToolOutcome twice = this.call("document_texts_change", this.args("changes", List.of(
                this.change(mira, "name", "Mira"), this.change(mira, "name", "Mara"))));
        assertThat(twice.error()).as(twice.text()).isTrue();
        assertThat(twice.text()).contains("twice", "Nothing was changed");
        assertThat(this.holding("Mira") + this.holding("Mara")).isZero();
        assertThat(this.tables()).isZero();
    }

    @Test
    @DisplayName("a text read as something where no row exists is refused: from must be empty there")
    void textsCheckFromWithoutRow() {
        this.enableTexts();
        final String mira = this.character("Mira");
        final String dialog = this.dialog(mira);
        final String before = this.content(mira);
        final ToolOutcome line = this.call("document_texts_change", this.args("changes", List.of(Map.of(
                "document", dialog, "slot", "n.hello", "from", "Old line", "text", "New line"))));
        assertThat(line.error()).as("the line has no row, so it never read \"Old line\": " + line.text()).isTrue();
        assertThat(this.holding("New line")).isZero();
        final ToolOutcome name = this.call("document_texts_change", this.args("changes", List.of(Map.of(
                "document", mira, "slot", "name", "from", "Mira", "text", "Mara"))));
        assertThat(name.error()).as("the name has no row, so it never read \"Mira\": " + name.text()).isTrue();
        assertThat(this.holding("Mara")).isZero();
        assertThat(this.content(mira)).as("the character links no row").isEqualTo(before);
    }

    @Test
    @DisplayName("texts need the right to change the document and Translation's tables, and a document of the project")
    void textsNeedRights() {
        this.enableTexts();
        final String mira = this.character("Mira");
        final String before = this.content(mira);
        final Map<String, ModuleGrant> reading = new LinkedHashMap<>();
        final Map<String, ModuleGrant> noTables = new LinkedHashMap<>();
        final List<Action> all = List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE);
        for (final String module : CORE) {
            reading.put(module, new ModuleGrant(List.of(), all, Map.of(), false));
            noTables.put(module, new ModuleGrant(List.of(), all, Map.of(), false));
        }
        reading.put("core.npc", new ModuleGrant(List.of(), List.of(Action.READ), Map.of(), false));
        noTables.put("core.translation", new ModuleGrant(List.of(), List.of(Action.READ), Map.of(), false));
        for (final Map<String, ModuleGrant> modules : List.of(reading, noTables)) {
            final Actor limited = this.rig.connect(this.world, "Begrenzt" + modules.hashCode(),
                    AgentMode.ACCEPT_ALL, new ConnectionGrant(List.of(new ProjectGrant(
                            this.world.project().toString(), Optional.empty(), Optional.empty(), modules, false))));
            final ToolOutcome refused = this.call("document_texts_change", this.args("changes", List.of(
                    this.change(mira, "name", "Mira"))), limited);
            assertThat(refused.error()).as(refused.text()).isTrue();
            assertThat(refused.text()).contains("may not");
            assertThat(this.content(mira)).isEqualTo(before);
            assertThat(this.holding("Mira")).isZero();
            assertThat(this.tables()).isZero();
        }
        final ContentRig.World other = this.rig.world("EDITOR");
        final String foreign = other.doc("noteTop").id().toString();
        final ToolOutcome elsewhere = this.call("document_texts_change", this.args("changes", List.of(
                this.change(foreign, "name", "Elsewhere"))));
        assertThat(elsewhere.error()).isTrue();
        assertThat(elsewhere.text()).contains("There is no document " + foreign);
        assertThat(this.holding("Elsewhere")).isZero();
    }

    @Test
    @DisplayName("when one text of a call is refused, no other text, row, link or history entry of the call is stored")
    void textsAllOrNothing() {
        this.enableTexts();
        final String mira = this.character("Mira");
        final String tomas = this.character("Tomas");
        this.answer("document_texts_change", this.args("changes", List.of(this.change(mira, "name", "Mira"))));
        this.answer("document_texts_change", this.args("changes", List.of(this.change(tomas, "name", "Tomas"))));
        final String dialog = this.dialog(mira);
        this.answer("document_texts_change", this.args("changes", List.of(this.change(dialog, "n.hello", "Hello"))));
        final List<String> tablesBefore = this.tableContents();
        final String miraBefore = this.content(mira);
        final String tomasBefore = this.content(tomas);
        final int historyBefore = this.answer("document_history_read", this.args("document", mira, "mine", true))
                .path("changes").size();

        final ToolOutcome refused = this.call("document_texts_change", this.args("changes", List.of(
                this.change(mira, "description", "A sailor."),
                Map.of("document", dialog, "slot", "n.hello", "from", "Wrong", "text", "Bye"),
                this.change(tomas, "description", "A fisher."))));
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(this.tableContents()).as("no table changed").isEqualTo(tablesBefore);
        assertThat(this.content(mira)).isEqualTo(miraBefore);
        assertThat(this.content(tomas)).isEqualTo(tomasBefore);
        assertThat(this.holding("A sailor.") + this.holding("A fisher.") + this.holding("Bye")).isZero();
        assertThat(this.answer("document_history_read", this.args("document", mira, "mine", true)).path("changes")
                .size()).as("no history entry").isEqualTo(historyBefore);
    }

    /**
     * Reads the project's problems once the checks settled.
     *
     * @return the settled answer
     */
    @NotNull
    private JsonNode settledProblems() {
        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                assertThat(this.checks.awaitIdle(Patience.of(Duration.ofSeconds(20))))
                        .as("the checks settle in time").isTrue();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the checks", interrupted);
            }
            final JsonNode problems = this.answer("problems_read", this.args());
            if (!problems.path("checking").asBoolean(false)) {
                return problems;
            }
        }
        throw new AssertionError("The problems never settled");
    }

    /**
     * Reads the version of the project's languages.
     *
     * @return the version
     */
    private long languageVersion() {
        final HttpTestClient.Answer read = this.world.admin().send("GET", this.world.path() + "/languages", null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree().path("version").asLong();
    }

    /**
     * Turns modules on in the project.
     *
     * @param modules the modules, dependencies first
     */
    private void enable(@NotNull final String... modules) {
        for (final String module : modules) {
            final HttpTestClient.Answer enabled = this.world.admin().send("PUT", this.world.path() + "/modules/"
                    + module, null);
            assertThat(enabled.status()).as(enabled.body()).isBetween(200, 204);
        }
    }

    /**
     * Builds a change of a text that has none yet.
     *
     * @param document the document
     * @param slot     the slot
     * @param text     the new text
     * @return the change
     */
    @NotNull
    private Map<String, Object> change(@NotNull final String document,
                                       @NotNull final String slot,
                                       @NotNull final String text) {
        return Map.of("document", document, "slot", slot, "from", "", "text", text);
    }

    /**
     * Returns the ids the parts of a dialog node call got, by the ids the call gave them.
     *
     * @param added the answer of the call
     * @return the new id of each named part
     */
    @NotNull
    private static Map<String, String> idsOf(@NotNull final JsonNode added) {
        final Map<String, String> ids = new LinkedHashMap<>();
        for (final JsonNode part : added.path("added")) {
            if (part.path("label").isString()) {
                ids.put(part.path("label").asString(), part.path("id").asString());
            }
        }
        return ids;
    }

    /**
     * Reads the source texts a document uses, by their slots; texts set aside are left out.
     *
     * @param document the document
     * @return the source text of each slot in use
     */
    @NotNull
    private Map<String, String> slotTexts(@NotNull final String document) {
        final JsonNode rows = this.answer("translation__document_texts_read", this.args("document", document,
                "languages", List.of("en")));
        final Map<String, String> texts = new LinkedHashMap<>();
        for (final JsonNode row : rows.path("texts")) {
            texts.put(row.path("slot").asString(), row.path("source").asString());
        }
        return texts;
    }

    /**
     * Turns on the modules whose documents keep texts in translation tables.
     */
    private void enableTexts() {
        this.enable("core.translation", "core.map", "core.world", "core.npc", "core.dialog");
    }

    /**
     * Creates a character through the generic creation tool.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    private String character(@NotNull final String name) {
        return this.answer("document_create", this.args("module", "core.npc", "type", "character", "name", name))
                .path("document").asString();
    }

    /**
     * Creates a dialog in which a character speaks one line, {@code hello}, that has no text yet.
     *
     * @param speaker the character's id
     * @return the dialog's id
     */
    @NotNull
    private String dialog(@NotNull final String speaker) {
        final ObjectNode content = (ObjectNode) this.answer("document_template_read", this.args("module",
                "core.dialog", "type", "dialog")).path("content").deepCopy();
        content.putArray("cast").addObject().put("id", "speaker").putObject("who").putObject("character")
                .put("document", speaker);
        content.putArray("nodes").addObject().put("id", "hello").put("kind", "line").putObject("line")
                .put("speaker", "speaker");
        return this.answer("document_create", this.args("module", "core.dialog", "type", "dialog", "name",
                "Dialog " + UUID.randomUUID(), "content", content)).path("document").asString();
    }

    /**
     * Reads a document's stored content.
     *
     * @param document the id
     * @return the content as stored
     */
    @NotNull
    private String content(@NotNull final String document) {
        return this.jdbc.sql("select content from document where id = ?").param(UUID.fromString(document))
                .query(String.class).single();
    }

    /**
     * Counts the project's documents whose content holds a text, such as a row of a translation table.
     *
     * @param text the text
     * @return how many hold it
     */
    private long holding(@NotNull final String text) {
        return this.jdbc.sql("select count(*) from document where project_id = ? and content like ?")
                .params(this.world.project(), "%\"" + text + "\"%").query(Long.class).single();
    }

    /**
     * Counts the project's translation tables.
     *
     * @return how many there are
     */
    private long tables() {
        return this.jdbc.sql("select count(*) from document where project_id = ? and module_id = ? and type_name = ?")
                .params(this.world.project(), "core.translation", "table").query(Long.class).single();
    }

    /**
     * Reads the stored content of every translation table of the project.
     *
     * @return the contents, ordered by table id
     */
    @NotNull
    private List<String> tableContents() {
        return this.jdbc.sql("select content from document where project_id = ? and module_id = ? and type_name = ? "
                        + "order by id").params(this.world.project(), "core.translation", "table")
                .query(String.class).list();
    }

    /**
     * Counts the suggestions of the project, of every agent and in every state.
     *
     * @return how many there are
     */
    private long suggestions() {
        return this.jdbc.sql("select count(*) from suggestion where project_id = ?").param(this.world.project())
                .query(Long.class).single();
    }

    /**
     * Counts the project's documents of a name.
     *
     * @param name the name
     * @return how many there are
     */
    private long count(@NotNull final String name) {
        return this.jdbc.sql("select count(*) from document where project_id = ? and name = ?")
                .params(this.world.project(), name).query(Long.class).single();
    }

    /**
     * Builds a grant that reaches the fixture and the core modules with the given actions.
     *
     * @param actions the actions
     * @return the grant
     */
    @NotNull
    private ConnectionGrant grant(@NotNull final List<Action> actions) {
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), actions, Map.of(), false));
        for (final String module : CORE) {
            modules.put(module, new ModuleGrant(List.of(), actions, Map.of(), false));
        }
        return new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(), Optional.empty(),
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
     * Calls a tool as the agent under test.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @return the outcome
     */
    @NotNull
    private ToolOutcome call(@NotNull final String name, @NotNull final Map<String, Object> arguments) {
        return this.call(name, arguments, this.agent);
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
}
