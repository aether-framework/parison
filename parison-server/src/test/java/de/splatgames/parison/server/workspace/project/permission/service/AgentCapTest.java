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

package de.splatgames.parison.server.workspace.project.permission.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.Actors;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.content.live.service.access.LiveAccessService;
import de.splatgames.parison.server.content.live.service.access.LiveAgent;
import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.policy.AgentModes;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.identity.agent.policy.Routing;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionChange;
import de.splatgames.parison.server.identity.agent.service.ConnectionPage;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.identity.agent.service.RevokeResult;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.permission.ScopeTouch;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks the agent cap end to end on a server: an agent reaches no more than its person, its grant and the project's
 * policy allow, the role and folder chokepoints answer for it on its requests, and revoking, switching agents off or
 * a disabled person stops it on the next question.
 *
 * <p>The actor of the current request and the connection store are test doubles, so the test does not depend on the
 * sign-in at the agents' endpoint.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = {ParisonServerApplication.class, AgentCapTest.Doubles.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:agentcap;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class AgentCapTest {

    /**
     * The actor the test double reports for the current request, or {@code null} for none.
     */
    private static final ThreadLocal<Actor> CURRENT = new ThreadLocal<>();

    /**
     * The connections the test double knows.
     */
    private static final Map<UUID, AgentConnection> CONNECTIONS = new ConcurrentHashMap<>();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Computes effective access.
     */
    @Autowired
    private Permissions permissions;

    /**
     * The role chokepoint.
     */
    @Autowired
    private ProjectAccess projectAccess;

    /**
     * The folder chokepoint.
     */
    @Autowired
    private FolderAccess folderAccess;

    /**
     * Answers the live channel's access questions.
     */
    @Autowired
    private LiveAccessService live;

    /**
     * Routes agents' edits.
     */
    @Autowired
    private AgentModes modes;

    /**
     * Changes project policies.
     */
    @Autowired
    private AgentPolicyService policies;

    /**
     * Reads accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * Writes settings and switches.
     */
    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    /**
     * A name part unique to the test.
     */
    private String run;

    /**
     * The project's owner.
     */
    private HttpTestClient owner;

    /**
     * The project's id.
     */
    private UUID projectId;

    /**
     * Another project of the same person, which the grant does not reach.
     */
    private UUID otherId;

    /**
     * The editor whose agent is tested.
     */
    private UserEntity aiko;

    /**
     * Aiko's agent.
     */
    private AgentRef agent;

    @BeforeEach
    void createProjects() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "olga" + this.run);
        admin.createUser(this.port, "aiko" + this.run);
        this.projectId = this.project("Harbor");
        this.otherId = this.project("Other");
        this.aiko = this.users.findByUsername("aiko" + this.run).orElseThrow();
        this.agent = new AgentRef(UUID.randomUUID(), "Claude", false, AgentFixtures.CLIENT_ID, null);
        this.connect(AgentMode.ACCEPT_ALL, this.translationGrant(List.of("ja")), null);
        this.switchAgents(true);
    }

    @AfterEach
    void forgetActor() {
        CURRENT.remove();
        this.switchAgents(false);
    }

    @Test
    @DisplayName("a translator's agent changes only Japanese texts of the translation module, never the map")
    void translatorAgent() {
        final EffectiveAccess access = this.permissions.of(this.projectId, this.actor());
        final DocumentPlace table = this.place("core.translation", "table");
        final DocumentPlace map = this.place("core.map", "map");

        assertThat(access.role()).contains(ProjectRole.EDITOR);
        assertThat(access.may(Action.CHANGE, table)).isTrue();
        assertThat(access.may(Action.DELETE, table)).as("deleting is not granted").isFalse();
        assertThat(access.may(Action.READ, map)).isFalse();
        assertThat(access.module("core.map")).isEqualTo(ModuleAccess.NONE);
        assertThat(access.mayTouch(table, new ScopeTouch("core.translation", Map.of("language", Set.of("ja")))))
                .isTrue();
        assertThat(access.mayTouch(table, new ScopeTouch("core.translation", Map.of("language", Set.of("de")))))
                .isFalse();
        assertThat(access.mayTouch(table, new ScopeTouch("core.translation", Map.of(), Set.of("language"))))
                .as("a whole-scope change is refused to a narrowed grant").isFalse();
        assertThat(this.modes.route(access, Action.CHANGE, table, false)).isEqualTo(Routing.STORE);
        assertThat(this.modes.route(access, Action.CHANGE, table, true)).isEqualTo(Routing.SUGGEST);
        assertThat(this.modes.route(access, Action.CHANGE, map, false)).isEqualTo(Routing.REFUSE);

        final EffectiveAccess person = this.permissions.of(this.projectId, Actor.of(this.aiko));
        assertThat(person.may(Action.READ, map)).as("the person herself is not narrowed").isTrue();
        assertThat(person.mayTouch(table, new ScopeTouch("core.translation", Map.of("language", Set.of("de")))))
                .isTrue();
    }

    @Test
    @DisplayName("an agent whose credential may only read reads at most, whatever its grant allows")
    void readOnlyCredentialReads() {
        final AgentRef reader = new AgentRef(this.agent.connectionId(), this.agent.name(), false,
                AgentFixtures.CLIENT_ID, null, true);
        final EffectiveAccess access = this.permissions.of(this.projectId, new Actor(this.aiko, reader));
        final DocumentPlace table = this.place("core.translation", "table");

        assertThat(access.may(Action.READ, table)).isTrue();
        for (final Action write : List.of(Action.ADD, Action.CHANGE, Action.DELETE)) {
            assertThat(access.may(write, table)).as(write.name()).isFalse();
        }
        assertThat(access.module("core.translation")).isEqualTo(ModuleAccess.READ);
        assertThat(access.mayTouch(table, new ScopeTouch("core.translation", Map.of("language", Set.of("ja")))))
                .isFalse();
        assertThat(reader.withCall(UUID.randomUUID()).readOnly()).as("a call keeps the credential's limit").isTrue();
        assertThat(this.permissions.of(this.projectId, this.actor()).may(Action.CHANGE, table))
                .as("the same connection with a writing credential changes").isTrue();
    }

    @Test
    @DisplayName("on the agent's request the role and folder chokepoints answer for the agent, for others not")
    void chokepointsCapTheAgent() {
        CURRENT.set(this.actor());
        assertThat(this.projectAccess.roleOf(this.projectId, this.aiko)).contains(ProjectRole.EDITOR);
        assertThat(this.projectAccess.roleOf(this.otherId, this.aiko)).as("a project the grant does not reach")
                .isEmpty();
        assertThat(this.projectAccess.personRoleOf(this.otherId, this.aiko)).contains(ProjectRole.EDITOR);
        assertThatThrownBy(() -> this.folderAccess.lens(this.otherId, this.aiko)).isInstanceOf(ApiException.class);
        assertThat(this.folderAccess.lenses(this.aiko, List.of(this.projectId, this.otherId))).containsOnlyKeys(
                this.projectId);
        final UserEntity olga = this.users.findByUsername("olga" + this.run).orElseThrow();
        assertThat(this.projectAccess.roleOf(this.otherId, olga)).as("someone else's role is theirs")
                .contains(ProjectRole.OWNER);
        final FolderAccess.RowScope rows = this.folderAccess.rows(this.aiko, null);
        assertThat(rows.all()).isFalse();
        assertThat(rows.projects()).containsExactly(this.projectId);
        assertThat(rows.condition("p", "f")).contains(":scopeProjects");
        assertThat(rows.admits(this.otherId, null)).isFalse();
        assertThat(rows.admits(this.projectId, null)).isTrue();
        assertThat(rows.hiddenModules()).contains("core.map");

        CURRENT.remove();
        assertThat(this.projectAccess.roleOf(this.otherId, this.aiko)).contains(ProjectRole.EDITOR);
        assertThat(this.folderAccess.rows(this.aiko, null).projects()).isNull();
    }

    @Test
    @DisplayName("an administrator's agent never acts as owner or administrator of a project")
    void administratorsAgentIsCapped() {
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        final AgentRef adminAgent = new AgentRef(UUID.randomUUID(), "Bot", true, AgentFixtures.CLIENT_ID, null);
        CONNECTIONS.put(adminAgent.connectionId(), new AgentConnection(adminAgent.connectionId(), admin.id(),
                AgentFixtures.CLIENT_ID, "Claude", "claude.ai", "Bot", true, AgentMode.ACCEPT_ALL,
                this.translationGrant(List.of()), AgentFixtures.NOW, null, null));
        final Actor actor = new Actor(admin, adminAgent);

        assertThat(this.permissions.of(this.projectId, actor).role()).contains(ProjectRole.EDITOR);
        CURRENT.set(actor);
        assertThat(this.projectAccess.roleOf(this.projectId, admin)).contains(ProjectRole.EDITOR);
        assertThat(this.folderAccess.lens(this.projectId, admin).exempt()).isFalse();
        assertThat(this.folderAccess.rows(admin, this.projectId).all()).isFalse();
    }

    @Test
    @DisplayName("revoking, switching agents off, a project's switch and a disabled person stop the agent at once")
    void stopsOnTheNextQuestion() {
        final DocumentPlace table = this.place("core.translation", "table");
        assertThat(this.permissions.of(this.projectId, this.actor()).may(Action.READ, table)).isTrue();

        this.switchAgents(false);
        assertThat(this.permissions.of(this.projectId, this.actor()).may(Action.READ, table)).isFalse();
        this.switchAgents(true);

        this.jdbc.update("update project set agents_enabled = false where id = :project",
                new MapSqlParameterSource("project", this.projectId));
        assertThat(this.permissions.of(this.projectId, this.actor()).role()).isEmpty();
        this.jdbc.update("update project set agents_enabled = true where id = :project",
                new MapSqlParameterSource("project", this.projectId));
        assertThat(this.permissions.of(this.projectId, this.actor()).role()).isPresent();

        this.connect(AgentMode.ACCEPT_ALL, this.translationGrant(List.of("ja")), Instant.now());
        assertThat(this.permissions.of(this.projectId, this.actor()).may(Action.READ, table)).isFalse();
        CURRENT.set(this.actor());
        assertThat(this.projectAccess.roleOf(this.projectId, this.aiko)).isEmpty();
        CURRENT.remove();

        this.connect(AgentMode.ACCEPT_ALL, this.translationGrant(List.of("ja")), null);
        final UserEntity stranger = AgentFixtures.person("stranger" + this.run);
        assertThat(this.permissions.of(this.projectId, new Actor(stranger, this.agent)).role())
                .as("a connection is only its own person's").isEmpty();
    }

    @Test
    @DisplayName("the project policy only makes agents stricter: suggestions first, and no deleting")
    void policyNarrows() {
        this.connect(AgentMode.ACCEPT_ALL, new ConnectionGrant(List.of(new ProjectGrant(this.projectId.toString(),
                Optional.empty(), Optional.empty(), Map.of("core.translation", new ModuleGrant(List.of(),
                        List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE), Map.of(), false)), false))),
                null);
        final DocumentPlace table = this.place("core.translation", "table");
        final EffectiveAccess before = this.permissions.of(this.projectId, this.actor());
        assertThat(before.may(Action.DELETE, table)).as("the default policy allows no deleting").isFalse();
        assertThat(before.mustSuggest(Action.CHANGE, table)).isFalse();

        final UserEntity olga = this.users.findByUsername("olga" + this.run).orElseThrow();
        this.policies.change(olga, this.projectId, AgentMode.SUGGEST_FIRST, Set.of(Action.ADD, Action.CHANGE,
                Action.DELETE), true, false);
        final EffectiveAccess after = this.permissions.of(this.projectId, this.actor());
        assertThat(after.may(Action.DELETE, table)).isTrue();
        assertThat(after.mustSuggest(Action.CHANGE, table)).isTrue();
        assertThat(this.modes.route(after, Action.ADD, table, false)).isEqualTo(Routing.SUGGEST);
        assertThatThrownBy(() -> this.policies.change(this.aiko, this.projectId, AgentMode.ACCEPT_ALL, Set.of(),
                false, false)).as("an editor sets no policy").isInstanceOf(ApiException.class);
    }

    @Test
    @DisplayName("the live channel answers an agent participant with the agent's access, and stops it once revoked")
    void liveParticipant() {
        final String path = "/api/v1/projects/" + this.projectId;
        final String table = this.owner.send("POST", path + "/documents", HttpTestClient.json(Map.of("module",
                "core.translation", "type", "table", "name", "Table"))).location();
        final String map = this.owner.send("POST", path + "/documents", HttpTestClient.json(Map.of("module",
                "core.map", "type", "map", "name", "Harbor"))).location();
        final LivePerson participant = new LivePerson(this.aiko.id(), this.aiko.username(), this.aiko.displayName(),
                this.agent.connectionId(), new LiveAgent(this.agent.connectionId(), "Claude", false));
        final LivePerson herself = new LivePerson(this.aiko.id(), this.aiko.username(), this.aiko.displayName());

        assertThat(this.live.document(this.projectId, id(table), participant)).isEqualTo(LiveDocumentAccess.CHANGE);
        assertThat(this.live.document(this.projectId, id(map), participant)).isEqualTo(LiveDocumentAccess.NONE);
        assertThat(this.live.document(this.projectId, id(map), herself)).isEqualTo(LiveDocumentAccess.CHANGE);

        this.connect(AgentMode.ACCEPT_ALL, this.translationGrant(List.of("ja")), Instant.now());
        assertThat(this.live.document(this.projectId, id(table), participant)).isEqualTo(LiveDocumentAccess.NONE);
        assertThat(this.live.document(this.projectId, id(table), herself)).isEqualTo(LiveDocumentAccess.CHANGE);
    }

    /**
     * Returns the id at the end of a path.
     *
     * @param path the path
     * @return the id
     */
    @NotNull
    private static UUID id(@NotNull final String path) {
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    /**
     * Returns Aiko's agent as an actor.
     *
     * @return the actor
     */
    @NotNull
    private Actor actor() {
        return new Actor(this.aiko, this.agent);
    }

    /**
     * Returns a place of a document in the project, at its top.
     *
     * @param module the module
     * @param type   the type
     * @return the place
     */
    @NotNull
    private DocumentPlace place(@NotNull final String module, @NotNull final String type) {
        return new DocumentPlace(this.projectId, UUID.randomUUID(), module, type, null);
    }

    /**
     * Returns a grant of the translation module in the project, reading and changing.
     *
     * @param languages the languages the agent may change, or empty for every language
     * @return the grant
     */
    @NotNull
    private ConnectionGrant translationGrant(@NotNull final List<String> languages) {
        return new ConnectionGrant(List.of(new ProjectGrant(this.projectId.toString(), Optional.empty(),
                Optional.empty(), Map.of("core.translation", new ModuleGrant(List.of(),
                        List.of(Action.READ, Action.CHANGE), languages.isEmpty() ? Map.of()
                        : Map.of("language", languages), false)), false)));
    }

    /**
     * Stores Aiko's connection in the test double.
     *
     * @param mode    the mode
     * @param grant   the grant
     * @param revoked when it was revoked, or {@code null}
     */
    private void connect(@NotNull final AgentMode mode,
                         @NotNull final ConnectionGrant grant,
                         @Nullable final Instant revoked) {
        CONNECTIONS.put(this.agent.connectionId(), new AgentConnection(this.agent.connectionId(), this.aiko.id(),
                AgentFixtures.CLIENT_ID, "Claude", "claude.ai", "Claude", false, mode, grant, AgentFixtures.NOW, null,
                revoked));
    }

    /**
     * Switches agents on or off for the installation.
     *
     * @param on whether agents are on
     */
    private void switchAgents(final boolean on) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("value", Boolean.toString(on))
                .addValue("now", java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
        if (this.jdbc.update("update server_setting set setting_value = :value, updated_at = :now where name = "
                + "'agents.enabled'", parameters) == 0) {
            this.jdbc.update("insert into server_setting (name, setting_value, updated_at) values ('agents.enabled', "
                    + ":value, :now)", parameters);
        }
    }

    /**
     * Creates a project of Olga's with Aiko as editor and the translation and map modules on.
     *
     * @param name the project's name
     * @return the project's id
     */
    @NotNull
    private UUID project(@NotNull final String name) {
        final String path = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", name)))
                .location();
        this.owner.send("PUT", path + "/modules/core.translation", null);
        this.owner.send("PUT", path + "/modules/core.map", null);
        assertThat(this.owner.send("PUT", path + "/members/aiko" + this.run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    /**
     * The test doubles: the actor of the current request and the connection store.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Doubles {

        /**
         * Returns the actor double.
         *
         * @return the actors
         */
        @Bean
        @Primary
        @NotNull
        Actors testActors() {
            return new TestActors();
        }

        /**
         * Returns the connection store double.
         *
         * @return the connections
         */
        @Bean
        @Primary
        @NotNull
        AgentConnections testConnections() {
            return new FakeConnections();
        }
    }

    /**
     * Reports the actor the test set on its thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestActors implements Actors {

        /**
         * Returns the test's actor.
         *
         * @return the actor
         */
        @Override
        @NotNull
        public Actor current() {
            return this.currentIfAny().orElseThrow();
        }

        /**
         * Returns the test's actor, if it set one.
         *
         * @return the actor
         */
        @Override
        @NotNull
        public Optional<Actor> currentIfAny() {
            return Optional.ofNullable(CURRENT.get());
        }
    }

    /**
     * A connection store that only finds the test's connections.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeConnections implements AgentConnections {

        /**
         * Refuses; the test connects through the map.
         *
         * @param request ignored
         * @return never
         */
        @Override
        @NotNull
        public AgentConnection connect(@NotNull final ConnectionRequest request) {
            throw new UnsupportedOperationException();
        }

        /**
         * Finds a test connection.
         *
         * @param id the id
         * @return the connection, or empty
         */
        @Override
        @NotNull
        public Optional<AgentConnection> find(@NotNull final UUID id) {
            return Optional.ofNullable(CONNECTIONS.get(id));
        }

        /**
         * Lists a person's test connections.
         *
         * @param personId the person
         * @return the connections
         */
        @Override
        @NotNull
        @Unmodifiable
        public List<AgentConnection> of(@NotNull final UUID personId) {
            return CONNECTIONS.values().stream().filter(connection -> connection.personId().equals(personId))
                    .toList();
        }

        /**
         * Refuses; not needed here.
         *
         * @param by     ignored
         * @param cursor ignored
         * @param limit  ignored
         * @return never
         */
        @Override
        @NotNull
        public ConnectionPage all(@NotNull final Actor by, @Nullable final String cursor, final int limit) {
            throw new UnsupportedOperationException();
        }

        /**
         * Refuses; not needed here.
         *
         * @param by     ignored
         * @param id     ignored
         * @param change ignored
         * @return never
         */
        @Override
        @NotNull
        public AgentConnection change(@NotNull final Actor by,
                                      @NotNull final UUID id,
                                      @NotNull final ConnectionChange change) {
            throw new UnsupportedOperationException();
        }

        /**
         * Refuses; the test revokes through the map.
         *
         * @param by                ignored
         * @param id                ignored
         * @param undo              ignored
         * @param rejectSuggestions ignored
         * @return never
         */
        @Override
        @NotNull
        public RevokeResult revoke(@NotNull final Actor by,
                                   @NotNull final UUID id,
                                   final boolean undo,
                                   final boolean rejectSuggestions) {
            throw new UnsupportedOperationException();
        }

        /**
         * Records nothing.
         *
         * @param id ignored
         * @param at ignored
         */
        @Override
        public void touch(@NotNull final UUID id, @NotNull final Instant at) {
            // Nothing to record.
        }

        /**
         * Expires nothing.
         *
         * @param now ignored
         * @return zero
         */
        @Override
        public int expireUnused(@NotNull final Instant now) {
            return 0;
        }
    }
}
