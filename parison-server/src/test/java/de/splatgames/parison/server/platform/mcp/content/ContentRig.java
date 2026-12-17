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

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.service.RuleService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Sets up projects for the tests of agents' prompts, resources and core tools on a running server: an administrator
 * who owns the project, one member whose agent the test drives, two folders and documents of {@code test.desk} and
 * {@code test.contributor} in them, module rules and agent connections with any grant.
 *
 * <p>The server must load {@link DeskFixture#modulesDirectory()}. Every project has a fresh name, and every person a
 * fresh login, so tests in one server never meet each other's data.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ContentRig {

    /**
     * Numbers the runs of this JVM, for fresh names.
     */
    @NotNull
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The server's port.
     */
    private final int port;

    /**
     * Finds people.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Sets module rules.
     */
    @NotNull
    private final RuleService rules;

    /**
     * Stores agent connections.
     */
    @NotNull
    private final AgentConnections connections;

    /**
     * Writes settings.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Creates the rig.
     *
     * @param port        the server's port
     * @param users       finds people
     * @param rules       sets module rules
     * @param connections stores agent connections
     * @param jdbc        writes settings
     */
    public ContentRig(final int port,
                      @NotNull final UserRepository users,
                      @NotNull final RuleService rules,
                      @NotNull final AgentConnections connections,
                      @NotNull final JdbcClient jdbc) {
        this.port = port;
        this.users = Objects.requireNonNull(users, "users");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Creates a project with its member, folders and documents, and switches agents on.
     *
     * <p>Folders {@code A} and {@code B} lie at the top. Documents, every name containing {@code zz}: notes
     * {@code zz note top}, {@code zz note a} (in A) and {@code zz note b} (in B); the ledger {@code zz ledger a} (in
     * A); the roster {@code zz roster top}; the sheet {@code zz sheet b} (in B); the canvas {@code zz canvas top}.
     *
     * @param role the member's project role, {@code VIEWER}, {@code EDITOR} or {@code OWNER}
     * @return the project
     */
    @NotNull
    public World world(@NotNull final String role) {
        AgentSignIn.agents(this.jdbc, true, false);
        final String run = "cr" + RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient member = admin.createUser(this.port, "mira" + run);
        final String path = admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Desk " + run))).location();
        for (final String module : List.of(DeskFixture.ID, ContributorFixture.ID)) {
            assertThat(admin.send("PUT", path + "/modules/" + module, null).status()).isEqualTo(200);
        }
        assertThat(admin.send("PUT", path + "/members/mira" + run, HttpTestClient.json(Map.of("role", role)))
                .status()).isEqualTo(200);
        final UUID project = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
        final JsonNode a = admin.send("POST", path + "/folders", HttpTestClient.json(Map.of("name", "A"))).tree();
        final JsonNode b = admin.send("POST", path + "/folders", HttpTestClient.json(Map.of("name", "B"))).tree();
        final UUID folderA = UUID.fromString(a.get("id").asString());
        final UUID folderB = UUID.fromString(b.get("id").asString());
        final Map<String, Doc> documents = new LinkedHashMap<>();
        documents.put("noteTop", create(admin, path, DeskFixture.ID, "note", "zz note top", null));
        documents.put("noteA", create(admin, path, DeskFixture.ID, "note", "zz note a", folderA));
        documents.put("noteB", create(admin, path, DeskFixture.ID, "note", "zz note b", folderB));
        documents.put("ledgerA", create(admin, path, DeskFixture.ID, "ledger", "zz ledger a", folderA));
        documents.put("rosterTop", create(admin, path, ContributorFixture.ID, "roster", "zz roster top", null));
        documents.put("sheetB", create(admin, path, ContributorFixture.ID, "sheet", "zz sheet b", folderB));
        documents.put("canvasTop", create(admin, path, ContributorFixture.ID, "canvas", "zz canvas top", null));
        return new World(project, path, admin, member, this.users.findByUsername("admin").orElseThrow(),
                this.users.findByUsername("mira" + run).orElseThrow(), folderA, folderB,
                b.path("version").asLong(0), documents);
    }

    /**
     * Lets only the project's owners and administrators see a folder.
     *
     * @param world   the project
     * @param folder  the folder
     * @param version the folder's version
     */
    public void hide(@NotNull final World world, @NotNull final UUID folder, final long version) {
        final Map<String, Object> view = Map.of("restricted", true, "teams", List.of(), "people", List.of());
        assertThat(world.admin().send("PUT", world.path() + "/folders/" + folder + "/access",
                HttpTestClient.json(Map.of("view", view, "version", version))).status()).isEqualTo(200);
    }

    /**
     * Narrows what the member may do in a module.
     *
     * @param world  the project
     * @param module the module
     * @param access the most the member may do there
     */
    public void rule(@NotNull final World world, @NotNull final String module, @NotNull final ModuleAccess access) {
        this.rules.setModuleAccess(Actor.of(world.owner()), this.rules.memberWay(world.project(),
                world.person().username()), module, access);
    }

    /**
     * Connects an agent for the member.
     *
     * @param world the project
     * @param name  the agent's name
     * @param mode  the connection's mode
     * @param grant the grant
     * @return the agent and its person, without a call
     */
    @NotNull
    public Actor connect(@NotNull final World world,
                         @NotNull final String name,
                         @NotNull final AgentMode mode,
                         @NotNull final ConnectionGrant grant) {
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(world.person().id(),
                "test-client", "Claude", "claude.ai", name, false, mode, grant));
        return new Actor(world.person(), new AgentRef(connection.id(), name, false, "test-client", null));
    }

    /**
     * Creates a document as the administrator.
     *
     * @param admin  the administrator
     * @param path   the project's path
     * @param module the module
     * @param type   the type
     * @param name   the name
     * @param folder the folder, or {@code null} for the top
     * @return the document
     */
    @NotNull
    private static Doc create(@NotNull final HttpTestClient admin,
                              @NotNull final String path,
                              @NotNull final String module,
                              @NotNull final String type,
                              @NotNull final String name,
                              @Nullable final UUID folder) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", module);
        body.put("type", type);
        body.put("name", name);
        if (folder != null) {
            body.put("folder", folder.toString());
        }
        final HttpTestClient.Answer created = admin.send("POST", path + "/documents", HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return new Doc(UUID.fromString(created.location().substring(created.location().lastIndexOf('/') + 1)),
                module, type, name, folder);
    }

    /**
     * A project set up for a test.
     *
     * @param project   its id
     * @param path      its API path
     * @param admin     the administrator, who owns it
     * @param member    the member's browser
     * @param owner     the administrator's account
     * @param person    the member's account
     * @param folderA   the folder A
     * @param folderB   the folder B
     * @param versionB  the folder B's version
     * @param documents the documents by key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record World(@NotNull UUID project,
                        @NotNull String path,
                        @NotNull HttpTestClient admin,
                        @NotNull HttpTestClient member,
                        @NotNull UserEntity owner,
                        @NotNull UserEntity person,
                        @NotNull UUID folderA,
                        @NotNull UUID folderB,
                        long versionB,
                        @NotNull Map<String, Doc> documents) {

        /**
         * Returns one document.
         *
         * @param key its key
         * @return the document
         */
        @NotNull
        public Doc doc(@NotNull final String key) {
            return Objects.requireNonNull(this.documents.get(key), key);
        }
    }

    /**
     * A document of a project set up for a test.
     *
     * @param id     its id
     * @param module its module
     * @param type   its type
     * @param name   its name
     * @param folder its folder, or {@code null} at the top
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Doc(@NotNull UUID id,
                      @NotNull String module,
                      @NotNull String type,
                      @NotNull String name,
                      @Nullable UUID folder) {
    }
}
