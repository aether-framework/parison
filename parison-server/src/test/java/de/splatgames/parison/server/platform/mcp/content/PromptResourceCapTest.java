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

package de.splatgames.parison.server.platform.mcp.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentAddress;
import de.splatgames.parison.server.platform.mcp.content.prompt.HostPromptRegistry;
import de.splatgames.parison.server.platform.mcp.content.prompt.ResolvedPrompt;
import de.splatgames.parison.server.platform.mcp.content.resource.HostResourceRegistry;
import de.splatgames.parison.server.platform.mcp.core.search.FetchTool;
import de.splatgames.parison.server.platform.mcp.core.search.SearchTool;
import de.splatgames.parison.server.platform.mcp.tool.HostToolRegistry;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.permission.service.RuleService;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * No prompt, resource, search or fetch shows an agent what it may not read, under random grants and rules over the
 * real permission model.
 *
 * <p>Each seed builds a project with notes, a ledger, a roster, a sheet and a canvas at the top and in two folders,
 * gives the member a random role and random module rules, hides folder B from members at random, and connects an
 * agent with a random grant: some projects' modules, perhaps only some types, folders or documents. The expected
 * answer for every document is what the real {@link Permissions} say the agent may read; some cases are hidden for a
 * reason that needs no permission model at all (a module outside the grant, a document outside its list, a rule of
 * {@code NONE}, a hidden folder) and are checked against that reason too, so a permission model that answered wrong
 * could not make the test pass.
 *
 * <p>Then every surface is asked, and must show exactly the readable documents and nothing else:
 * <ul>
 *   <li>the resource list, page by page, documents and module resources, and its cursor, which opens for no other
 *       connection;</li>
 *   <li>reading every document as JSON and in a format, and every note's module resource: a hidden one fails exactly
 *       as one that does not exist;</li>
 *   <li>the prompt that attaches a note named by the caller, and the one that attaches every note the module
 *       lists;</li>
 *   <li>completions of a prompt's argument and of a template's variable;</li>
 *   <li>{@code search} and {@code fetch}.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class PromptResourceCapTest {

    /**
     * The directory with the fixture module jars.
     */
    private static final Path MODULES = DeskFixture.modulesDirectory();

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
     * Writes settings.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The permission model the expected answers come from.
     */
    @Autowired
    private Permissions permissions;

    /**
     * The resources under test.
     */
    @Autowired
    private HostResourceRegistry resources;

    /**
     * The prompts under test.
     */
    @Autowired
    private HostPromptRegistry prompts;

    /**
     * The projects agents reach.
     */
    @Autowired
    private HostToolRegistry tools;

    /**
     * The search under test.
     */
    @Autowired
    private SearchTool search;

    /**
     * The fetch under test.
     */
    @Autowired
    private FetchTool fetch;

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
     * Returns the seeds: four in the gate, all in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(4, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23,
                24);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("prompts, resources, completions, search and fetch show exactly what the agent may read")
    void leaksNothing(final long seed) {
        final Random random = new Random(seed);
        final ContentRig rig = new ContentRig(this.port, this.users, this.rules, this.connections, this.jdbc);
        final ContentRig.World world = rig.world(List.of("VIEWER", "EDITOR").get(random.nextInt(2)));
        final Map<String, ModuleAccess> rules = new LinkedHashMap<>();
        for (final String module : List.of(DeskFixture.ID, ContributorFixture.ID)) {
            final ModuleAccess access = List.of(ModuleAccess.NONE, ModuleAccess.READ, ModuleAccess.CHANGE)
                    .get(random.nextInt(3));
            rules.put(module, access);
            if (access != ModuleAccess.CHANGE) {
                rig.rule(world, module, access);
            }
        }
        final boolean hiddenB = random.nextBoolean();
        if (hiddenB) {
            rig.hide(world, world.folderB(), world.versionB());
        }
        final ProjectGrant granted = grant(random, world);
        this.check(rig, world, rules, hiddenB, granted, "seed " + seed);
    }

    @Test
    @DisplayName("a grant's folders and documents unite: a document in a granted folder is read though not listed")
    void foldersAndDocumentsUnite() {
        final ContentRig rig = new ContentRig(this.port, this.users, this.rules, this.connections, this.jdbc);
        final ContentRig.World world = rig.world("VIEWER");
        final Map<String, ModuleAccess> rules = new LinkedHashMap<>();
        rules.put(DeskFixture.ID, ModuleAccess.CHANGE);
        rules.put(ContributorFixture.ID, ModuleAccess.NONE);
        rig.rule(world, ContributorFixture.ID, ModuleAccess.NONE);
        final List<String> listed = new ArrayList<>();
        for (final String key : List.of("noteTop", "noteB", "rosterTop", "canvasTop")) {
            listed.add(world.doc(key).id().toString());
        }
        final ProjectGrant granted = new ProjectGrant(world.project().toString(),
                Optional.of(List.of(world.folderA().toString())), Optional.of(listed),
                Map.of(DeskFixture.ID, new ModuleGrant(List.of(), List.of(Action.READ), Map.of(), false),
                        ContributorFixture.ID, new ModuleGrant(List.of(), List.of(Action.READ), Map.of(), false)),
                false);
        final Set<UUID> readable = this.check(rig, world, rules, false, granted, "fixed");
        assertThat(readable).as("in folder A, listed, or both, and not under a rule of none")
                .containsExactlyInAnyOrder(world.doc("noteA").id(), world.doc("ledgerA").id(),
                        world.doc("noteTop").id(), world.doc("noteB").id());

        // Folder B holds a listed note: the agent learns its name and finds that note there, and nothing else in it.
        final Actor agent = rig.connect(world, "Lens fixed", AgentMode.ACCEPT_ALL, new ConnectionGrant(
                List.of(granted)));
        final FolderLens lens = this.permissions.of(world.project(), agent).folders();
        assertThat(lens.visibleIds()).as("only the granted folder is seen, so files and folders in B stay hidden")
                .containsExactly(world.folderA());
        assertThat(lens.sees(world.folderB())).as("folder B's files are not seen").isFalse();
        assertThat(lens.visibleFolders()).as("the folder list holds only A").extracting(FolderEntity::id)
                .containsExactly(world.folderA());
        assertThat(lens.location(world.folderB())).as("folder B's name is known").isEqualTo("B");
        assertThat(lens.seesDocument(world.folderB(), world.doc("noteB").id())).as("the listed note is found")
                .isTrue();
        assertThat(lens.seesDocument(world.folderB(), world.doc("sheetB").id())).as("an unlisted document is not")
                .isFalse();
        assertThat(lens.changes(world.folderB())).as("nothing in B is changed through the lens").isFalse();
    }

    /**
     * Connects an agent with a grant and asks every surface, which must show exactly what the agent may read.
     *
     * @param rig     the rig
     * @param world   the project, with the rules and the hidden folder already set
     * @param rules   the member's module rules
     * @param hiddenB whether folder B is hidden from members
     * @param granted the agent's grant
     * @param label   names the run in messages and connection names
     * @return the documents the agent may read
     */
    @NotNull
    private Set<UUID> check(@NotNull final ContentRig rig,
                            @NotNull final ContentRig.World world,
                            @NotNull final Map<String, ModuleAccess> rules,
                            final boolean hiddenB,
                            @NotNull final ProjectGrant granted,
                            @NotNull final String label) {
        final Actor agent = rig.connect(world, "Cap " + label, AgentMode.ACCEPT_ALL, new ConnectionGrant(
                List.of(granted)));
        final Actor other = rig.connect(world, "Other " + label, AgentMode.ACCEPT_ALL, new ConnectionGrant(
                List.of(granted)));
        final String run = label + ", rules " + rules + ", folder B hidden " + hiddenB + ", grant " + granted;

        final EffectiveAccess access = this.permissions.of(world.project(), agent);
        final Set<UUID> readable = new HashSet<>();
        for (final ContentRig.Doc doc : world.documents().values()) {
            final boolean may = access.may(Action.READ, new DocumentPlace(world.project(), doc.id(), doc.module(),
                    doc.type(), doc.folder()));
            if (surelyHidden(doc, granted, rules, hiddenB, world)) {
                assertThat(may).as("%s: %s is hidden by the grant, a rule or the folder", run, doc.name())
                        .isFalse();
            }
            if (may) {
                readable.add(doc.id());
            }
        }

        this.checkList(world, agent, other, readable, run);
        this.checkReads(world, agent, readable, run);
        this.checkPrompts(world, agent, readable, run);
        this.checkCompletions(world, agent, readable, run);
        this.checkSearch(world, agent, readable, run);
        return readable;
    }

    /**
     * Pages through the resource list and checks it against the readable documents.
     *
     * @param world    the project
     * @param agent    the agent
     * @param other    another agent of the same person
     * @param readable the documents the agent may read
     * @param run      the run, for messages
     */
    private void checkList(@NotNull final ContentRig.World world,
                           @NotNull final Actor agent,
                           @NotNull final Actor other,
                           @NotNull final Set<UUID> readable,
                           @NotNull final String run) {
        final List<String> listed = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            final ResourcePage page = this.resources.list(agent, cursor);
            page.resources().forEach(resource -> listed.add(resource.uri().toString()));
            cursor = page.next();
            if (cursor != null) {
                final String sealed = cursor;
                assertThatThrownBy(() -> this.resources.list(other, sealed)).as("%s: a cursor is the agent's own",
                        run).isInstanceOf(IllegalArgumentException.class);
            }
            pages++;
        } while (cursor != null && pages < 100);
        final Set<UUID> shown = new HashSet<>();
        for (final String uri : listed) {
            final UUID id = documentOf(world, uri);
            assertThat(id).as("%s: listed %s names a document of the project", run, uri).isNotNull();
            assertThat(readable).as("%s: listed %s", run, uri).contains(id);
            shown.add(id);
        }
        assertThat(shown).as("%s: every readable document is listed", run).containsExactlyInAnyOrderElementsOf(
                readable);
        for (final UUID id : readable) {
            assertThat(listed).as("%s: the JSON of every readable document is listed", run)
                    .contains(DocumentAddress.json(world.project(), id).uri());
        }
    }

    /**
     * Reads every document, every format and every note's module resource.
     *
     * @param world    the project
     * @param agent    the agent
     * @param readable the documents the agent may read
     * @param run      the run, for messages
     */
    private void checkReads(@NotNull final ContentRig.World world,
                            @NotNull final Actor agent,
                            @NotNull final Set<UUID> readable,
                            @NotNull final String run) {
        final UUID absent = UUID.randomUUID();
        for (final ContentRig.Doc doc : world.documents().values()) {
            final List<String> uris = new ArrayList<>(List.of(DocumentAddress.json(world.project(), doc.id()).uri()));
            if (doc.type().equals("roster")) {
                uris.add(DocumentAddress.json(world.project(), doc.id()).inFormat("csv").uri());
            }
            if (doc.type().equals("note")) {
                uris.add(DocumentAddress.json(world.project(), doc.id()).inFormat("txt").uri());
                uris.add(noteText(world, doc.id().toString()));
            }
            for (final String uri : uris) {
                final Optional<String> failure = this.read(agent, uri);
                if (readable.contains(doc.id())) {
                    assertThat(failure).as("%s: %s is readable", run, uri).isEmpty();
                } else {
                    final String twin = uri.replace(doc.id().toString(), absent.toString());
                    assertThat(failure).as("%s: %s is hidden", run, uri).isPresent();
                    assertThat(failure.get().replace(doc.id().toString(), "X")).as("%s: hidden reads as missing",
                            run).isEqualTo(this.read(agent, twin).orElseThrow().replace(absent.toString(), "X"));
                }
            }
        }
    }

    /**
     * Renders the prompts: one per note named by the caller, and the digest of every note.
     *
     * @param world    the project
     * @param agent    the agent
     * @param readable the documents the agent may read
     * @param run      the run, for messages
     */
    private void checkPrompts(@NotNull final ContentRig.World world,
                              @NotNull final Actor agent,
                              @NotNull final Set<UUID> readable,
                              @NotNull final String run) {
        final boolean offered = this.prompts.visible(agent).stream()
                .anyMatch(prompt -> prompt.name().equals(DeskFixture.REVIEW));
        final Map<String, String> project = Map.of(HostPromptRegistry.PROJECT, world.project().toString());
        if (!offered) {
            assertThatThrownBy(() -> this.prompts.resolve(agent, DeskFixture.REVIEW, project)).as(
                    "%s: a prompt of a module the agent does not see is unknown", run)
                    .isInstanceOf(IllegalArgumentException.class);
            return;
        }
        final String absent = UUID.randomUUID().toString();
        final String missing = this.render(agent, world, absent).orElseThrow().replace(absent, "X");
        for (final ContentRig.Doc doc : world.documents().values()) {
            if (!doc.type().equals("note")) {
                continue;
            }
            final Optional<String> failure = this.render(agent, world, doc.id().toString());
            if (readable.contains(doc.id())) {
                assertThat(failure).as("%s: the review of %s renders", run, doc.name()).isEmpty();
            } else {
                assertThat(failure).as("%s: the review of hidden %s fails", run, doc.name()).isPresent();
                assertThat(failure.get().replace(doc.id().toString(), "X")).as("%s: as for a missing note", run)
                        .isEqualTo(missing);
            }
        }
        final Map<String, String> digest = new LinkedHashMap<>(project);
        digest.put("focus", "names");
        final ResolvedPrompt resolved = this.prompts.resolve(agent, DeskFixture.DIGEST, digest);
        final Set<UUID> attached = new HashSet<>();
        for (final ResolvedPrompt.Message message : resolved.messages()) {
            if (message.resource() != null) {
                final UUID id = documentOf(world, message.resource().uri().toString());
                assertThat(readable).as("%s: the digest attaches %s", run, message.resource().uri()).contains(id);
                attached.add(id);
            }
        }
        final Set<UUID> notes = new HashSet<>();
        world.documents().values().stream().filter(doc -> doc.type().equals("note") && readable.contains(doc.id()))
                .forEach(doc -> notes.add(doc.id()));
        assertThat(attached).as("%s: the digest attaches every readable note", run)
                .containsExactlyInAnyOrderElementsOf(notes);
    }

    /**
     * Asks for completions of a prompt's argument and of a template's variable.
     *
     * @param world    the project
     * @param agent    the agent
     * @param readable the documents the agent may read
     * @param run      the run, for messages
     */
    private void checkCompletions(@NotNull final ContentRig.World world,
                                  @NotNull final Actor agent,
                                  @NotNull final Set<UUID> readable,
                                  @NotNull final String run) {
        final Map<String, String> project = Map.of("project", world.project().toString());
        for (final String value : this.prompts.complete(agent, DeskFixture.REVIEW, "note", "", project)) {
            assertThat(readable).as("%s: the note completion offers %s", run, value).contains(UUID.fromString(value));
        }
        final List<String> documents = this.resources.complete(agent, DocumentAddress.JSON_TEMPLATE, "document", "",
                project);
        for (final String value : documents) {
            assertThat(readable).as("%s: the document completion offers %s", run, value)
                    .contains(UUID.fromString(value));
        }
        assertThat(documents).as("%s: every readable document completes", run).hasSize(readable.size());
    }

    /**
     * Searches for the text every document's name holds, and fetches every document.
     *
     * @param world    the project
     * @param agent    the agent
     * @param readable the documents the agent may read
     * @param run      the run, for messages
     */
    private void checkSearch(@NotNull final ContentRig.World world,
                             @NotNull final Actor agent,
                             @NotNull final Set<UUID> readable,
                             @NotNull final String run) {
        final List<UUID> reached = this.tools.reach(agent).stream().map(ProjectReach::projectId).toList();
        final ObjectNode query = JsonNodeFactory.instance.objectNode().put("query", "zz");
        final ToolOutcome found = this.search.call(new CoreToolCall(agent, query, reached, () -> false));
        assertThat(found.error()).as("%s: search answers", run).isFalse();
        final Set<UUID> hits = new HashSet<>();
        for (final JsonNode result : java.util.Objects.requireNonNull(found.structured()).path("results")) {
            final UUID id = documentOf(world, result.path("id").asString());
            assertThat(readable).as("%s: search finds %s", run, result).contains(id);
            hits.add(id);
        }
        assertThat(hits).as("%s: search finds every readable document", run)
                .containsExactlyInAnyOrderElementsOf(readable);
        for (final ContentRig.Doc doc : world.documents().values()) {
            final ObjectNode id = JsonNodeFactory.instance.objectNode().put("id",
                    DocumentAddress.json(world.project(), doc.id()).uri());
            final ToolOutcome fetched = this.fetch.call(new CoreToolCall(agent, id, reached, () -> false));
            assertThat(fetched.error()).as("%s: fetch of %s", run, doc.name()).isEqualTo(!readable.contains(doc.id()));
        }
    }

    /**
     * Reads one resource.
     *
     * @param agent the agent
     * @param uri   the address
     * @return the failure's message, or empty if it was read
     */
    @NotNull
    private Optional<String> read(@NotNull final Actor agent, @NotNull final String uri) {
        try {
            this.resources.read(agent, URI.create(uri));
            return Optional.empty();
        } catch (final IllegalArgumentException refused) {
            return Optional.of(String.valueOf(refused.getMessage()));
        }
    }

    /**
     * Renders the review of one note.
     *
     * @param agent the agent
     * @param world the project
     * @param note  the note's id
     * @return the failure's message, or empty if it rendered
     */
    @NotNull
    private Optional<String> render(@NotNull final Actor agent,
                                    @NotNull final ContentRig.World world,
                                    @NotNull final String note) {
        try {
            this.prompts.resolve(agent, DeskFixture.REVIEW, Map.of(HostPromptRegistry.PROJECT,
                    world.project().toString(), "note", note));
            return Optional.empty();
        } catch (final IllegalArgumentException refused) {
            return Optional.of(String.valueOf(refused.getMessage()));
        }
    }

    /**
     * Builds a random grant of the project: some modules, perhaps only some types, folders or documents.
     *
     * @param random the run's random choices
     * @param world  the project
     * @return the grant
     */
    @NotNull
    private static ProjectGrant grant(@NotNull final Random random, @NotNull final ContentRig.World world) {
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        if (random.nextInt(4) > 0) {
            modules.put(DeskFixture.ID, new ModuleGrant(random.nextInt(3) == 0 ? List.of("note") : List.of(),
                    List.of(Action.READ), Map.of(), false));
        }
        if (random.nextInt(4) > 0) {
            modules.put(ContributorFixture.ID, new ModuleGrant(random.nextInt(3) == 0 ? List.of("roster")
                    : List.of(), List.of(Action.READ), Map.of(), false));
        }
        Optional<List<String>> folders = Optional.empty();
        if (random.nextInt(3) == 0) {
            final List<String> chosen = new ArrayList<>();
            if (random.nextBoolean()) {
                chosen.add(world.folderA().toString());
            }
            if (random.nextBoolean()) {
                chosen.add(world.folderB().toString());
            }
            folders = Optional.of(chosen);
        }
        Optional<List<String>> documents = Optional.empty();
        if (random.nextInt(3) == 0) {
            final List<String> chosen = new ArrayList<>();
            world.documents().values().stream().filter(doc -> random.nextBoolean())
                    .forEach(doc -> chosen.add(doc.id().toString()));
            documents = Optional.of(chosen);
        }
        return new ProjectGrant(world.project().toString(), folders, documents, modules, false);
    }

    /**
     * Tells whether a document is hidden for a reason that needs no permission model.
     *
     * <p>A grant's folders and documents unite: a document is placed in the grant when it is listed, sits in a listed
     * folder, or neither list is given. A document in a granted folder is reached though the list of documents leaves
     * it out.
     *
     * @param doc     the document
     * @param grant   the agent's grant
     * @param rules   the member's module rules
     * @param hiddenB whether folder B is hidden from members
     * @param world   the project
     * @return {@code true} if it is surely hidden
     */
    private static boolean surelyHidden(@NotNull final ContentRig.Doc doc,
                                        @NotNull final ProjectGrant grant,
                                        @NotNull final Map<String, ModuleAccess> rules,
                                        final boolean hiddenB,
                                        @NotNull final ContentRig.World world) {
        final ModuleGrant module = grant.modules().get(doc.module());
        final boolean listed = grant.documents().map(list -> list.contains(doc.id().toString())).orElse(false);
        final boolean inFolder = grant.folders().map(list -> doc.folder() != null
                && list.contains(doc.folder().toString())).orElse(false);
        final boolean placed = (grant.folders().isEmpty() && grant.documents().isEmpty()) || listed || inFolder;
        return module == null
                || (!module.types().isEmpty() && !module.types().contains(doc.type()))
                || !placed
                || rules.get(doc.module()) == ModuleAccess.NONE
                || (hiddenB && world.folderB().equals(doc.folder()));
    }

    /**
     * Returns the document an address of the project names: a document's resource or a note's module resource.
     *
     * @param world the project
     * @param uri   the address
     * @return the document, or {@code null} if the address names none of the project
     */
    @Nullable
    private static UUID documentOf(@NotNull final ContentRig.World world, @NotNull final String uri) {
        final Optional<DocumentAddress> address = DocumentAddress.parse(uri);
        if (address.isPresent()) {
            return address.get().project().equals(world.project()) ? address.get().document() : null;
        }
        final String prefix = noteText(world, "");
        final String start = prefix.substring(0, prefix.length() - ".txt".length());
        if (uri.startsWith(start) && uri.endsWith(".txt")) {
            return UUID.fromString(uri.substring(start.length(), uri.length() - ".txt".length()));
        }
        return null;
    }

    /**
     * Returns the address of a note's module resource.
     *
     * @param world the project
     * @param note  the note's id
     * @return the address
     */
    @NotNull
    private static String noteText(@NotNull final ContentRig.World world, @NotNull final String note) {
        return DeskFixture.NOTE_TEXT.replace("{project}", world.project().toString()).replace("{note}", note);
    }
}
