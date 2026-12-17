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


package de.splatgames.parison.server.workspace.project.permission.web.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.service.ScopeChoiceService;
import de.splatgames.parison.server.workspace.project.permission.web.v1.atlas.AtlasModule;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Tests of the listing of a project's scopes and their values for the rule pickers: only those who manage the
 * project's members may read it, never an agent, it lists the scopes of the modules the project has turned on in
 * their declared order with the values the project offers, a module that is off lists nothing, and a listing that
 * fails offers no values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = {ParisonServerApplication.class, ScopeChoicesApiTest.Doubles.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ScopeChoicesApiTest {

    /**
     * The directory with the fixture module's jar.
     */
    @NotNull
    private static final Path MODULES = AtlasJar.build("atlas-modules");

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Finds accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * Writes the agent switch.
     */
    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    /**
     * The agent connections, in memory.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The service behind the endpoint.
     */
    @Autowired
    private ScopeChoiceService choices;

    /**
     * A suffix that keeps this test's names apart from the other tests' in the shared database.
     */
    private String run;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * The project's path.
     */
    private String project;

    /**
     * Creates the test.
     */
    ScopeChoicesApiTest() {
        // JUnit instantiates it.
    }

    /**
     * Points the server at the fixture module.
     *
     * @param registry the properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates a project with the atlas turned on and two languages.
     */
    @BeforeEach
    void project() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "olga" + this.run);
        this.project = this.create("Sonnenbach");
        assertThat(this.owner.send("PUT", this.project + "/modules/" + AtlasModule.ID.value(), null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/languages", HttpTestClient.json(Map.of("source", "en",
                "languages", List.of("en", "ja"), "version", 0))).status()).isEqualTo(200);
    }

    /**
     * Lists every scope with its values for the owner, in declared order, and no values for a failing listing.
     */
    @Test
    @DisplayName("lists the turned-on module's scopes in declared order with the project's values")
    void shape() {
        final HttpTestClient.Answer answer = this.owner.send("GET", this.project + "/rules/scopes", null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        final JsonNode list = answer.tree();
        assertThat(list.size()).isEqualTo(3);
        assertThat(scope(list.get(0))).isEqualTo("acme.atlas language Language [en=EN, ja=JA]");
        assertThat(scope(list.get(1))).isEqualTo("acme.atlas region Region [north=The North, south=The South]");
        assertThat(scope(list.get(2))).as("a listing that fails offers nothing")
                .isEqualTo("acme.atlas broken Broken []");
    }

    /**
     * An administrator of the project may read it; editors, commenters and viewers may not, nor may someone who is no
     * member.
     */
    @Test
    @DisplayName("only those who manage the members may read it")
    void whoMayRead() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final Map<String, Integer> expected = Map.of("ADMIN", 200, "EDITOR", 403, "COMMENTER", 403, "VIEWER", 403);
        for (final Map.Entry<String, Integer> role : expected.entrySet()) {
            final String name = role.getKey().toLowerCase(Locale.ROOT) + this.run;
            final HttpTestClient member = admin.createUser(this.port, name);
            assertThat(this.owner.send("PUT", this.project + "/members/" + name, HttpTestClient.json(Map.of("role",
                    role.getKey()))).status()).isEqualTo(200);
            final HttpTestClient.Answer answer = member.send("GET", this.project + "/rules/scopes", null);
            assertThat(answer.status()).as(role.getKey() + ": " + answer.body()).isEqualTo(role.getValue());
            if (role.getValue() != 200) {
                assertThat(answer.body()).as("no value leaks into a refusal").doesNotContain("The North", "JA");
            }
        }
        final HttpTestClient stranger = admin.createUser(this.port, "stranger" + this.run);
        final HttpTestClient.Answer answer = stranger.send("GET", this.project + "/rules/scopes", null);
        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.body()).doesNotContain("The North");
    }

    /**
     * Lists for each person only the values they may change: all for an editor without rules and for the owner, the
     * rule's values for a narrowed editor, nothing for a viewer, a refusal without values for a stranger.
     */
    @Test
    @DisplayName("everyone may list the values they may give their agents: only what they may change themselves")
    void grantableToAgents() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String agents = this.project + "/agents/scopes";
        final HttpTestClient aiko = this.member(admin, "aiko", "EDITOR");
        final HttpTestClient vera = this.member(admin, "vera", "VIEWER");
        final HttpTestClient.Answer whole = aiko.send("GET", agents, null);
        assertThat(whole.status()).as(whole.body()).isEqualTo(200);
        assertThat(whole.tree().valueStream().map(ScopeChoicesApiTest::scope).toList()).as("an editor without "
                + "rules may give every value; a scope without values is left out").containsExactly(
                "acme.atlas language Language [en=EN, ja=JA]",
                "acme.atlas region Region [north=The North, south=The South]");

        assertThat(this.owner.send("PUT", this.project + "/rules/members/aiko" + this.run
                + "/modules/acme.atlas/scopes/language", HttpTestClient.json(Map.of("values", List.of("ja"))))
                .status()).isEqualTo(204);
        final HttpTestClient.Answer narrowed = aiko.send("GET", agents, null);
        assertThat(narrowed.tree().valueStream().map(ScopeChoicesApiTest::scope).toList()).as("a person limited to "
                + "Japanese may give only Japanese").containsExactly("acme.atlas language Language [ja=JA]",
                "acme.atlas region Region [north=The North, south=The South]");

        final HttpTestClient.Answer viewer = vera.send("GET", agents, null);
        assertThat(viewer.status()).isEqualTo(200);
        assertThat(viewer.tree().size()).as("a viewer changes nothing, so has nothing to give").isZero();
        assertThat(this.owner.send("GET", agents, null).tree().size()).as("the owner gets every value").isEqualTo(2);

        final HttpTestClient.Answer stranger = admin.createUser(this.port, "stranger" + this.run)
                .send("GET", agents, null);
        assertThat(stranger.status()).isEqualTo(404);
        assertThat(stranger.body()).doesNotContain("The North", "JA");
    }

    /**
     * Refuses the listing of grantable values to an agent, even one acting for the owner.
     */
    @Test
    @DisplayName("an agent never lists the values agents may be given")
    void grantableRefusesAgents() {
        this.agents(true);
        final UserEntity olga = this.users.findByUsername("olga" + this.run).orElseThrow();
        final UUID projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        final Actor agent = new Actor(olga, new AgentRef(UUID.randomUUID(), "Claude", false, AgentFixtures.CLIENT_ID,
                UUID.randomUUID()));
        assertThat(this.choices.grantable(projectId, Actor.of(olga))).hasSize(2);
        assertThatThrownBy(() -> this.choices.grantable(projectId, agent))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.status().value())
                        .isEqualTo(403));
    }

    /**
     * Adds a member with a role.
     *
     * @param admin the administrator who creates the account
     * @param name  the member's name, without the run
     * @param role  the role
     * @return the member's browser
     */
    @NotNull
    private HttpTestClient member(@NotNull final HttpTestClient admin,
                                  @NotNull final String name,
                                  @NotNull final String role) {
        final HttpTestClient member = admin.createUser(this.port, name + this.run);
        assertThat(this.owner.send("PUT", this.project + "/members/" + name + this.run, HttpTestClient.json(Map.of(
                "role", role))).status()).isEqualTo(200);
        return member;
    }

    /**
     * A project without the atlas lists nothing, and turning it off takes its scopes away.
     */
    @Test
    @DisplayName("a module turned off lists no scope and no value")
    void moduleOff() {
        final String other = this.create("Bare");
        final HttpTestClient.Answer bare = this.owner.send("GET", other + "/rules/scopes", null);
        assertThat(bare.status()).isEqualTo(200);
        assertThat(bare.tree().size()).isZero();

        assertThat(this.owner.send("DELETE", this.project + "/modules/" + AtlasModule.ID.value(), null).status())
                .isLessThan(300);
        final HttpTestClient.Answer off = this.owner.send("GET", this.project + "/rules/scopes", null);
        assertThat(off.status()).isEqualTo(200);
        assertThat(off.tree().size()).isZero();
        assertThat(off.body()).doesNotContain("The North", "acme.atlas");
    }

    /**
     * The owner's own agent, even with a grant on the atlas, is refused: agents never manage members.
     */
    @Test
    @DisplayName("an agent acting for the owner is refused")
    void agentRefused() {
        this.agents(true);
        final UserEntity olga = this.users.findByUsername("olga" + this.run).orElseThrow();
        final UUID projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(projectId.toString(),
                Optional.empty(), Optional.empty(), Map.of(AtlasModule.ID.value(), new ModuleGrant(List.of(),
                List.of(Action.READ, Action.ADD, Action.CHANGE), Map.of(), false)), false)));
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(olga.id(),
                AgentFixtures.CLIENT_ID, "Claude", "claude.ai", "Claude", false, AgentMode.ACCEPT_ALL, grant));
        final Actor agent = new Actor(olga, new AgentRef(connection.id(), "Claude", false, AgentFixtures.CLIENT_ID,
                UUID.randomUUID()));
        assertThat(this.choices.list(projectId, olga)).as("the owner herself").hasSize(3);
        assertThatThrownBy(() -> ActingAs.call(agent, () -> this.choices.list(projectId, olga)))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.status().value())
                        .isEqualTo(403));
    }

    /**
     * Creates a project of the owner.
     *
     * @param name the name's start
     * @return the project's path
     */
    @NotNull
    private String create(@NotNull final String name) {
        return this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", name + " " + this.run)))
                .location();
    }

    /**
     * Switches agents on or off for the server.
     *
     * @param on whether agents may connect
     */
    private void agents(final boolean on) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("value", Boolean.toString(on))
                .addValue("now", OffsetDateTime.now(ZoneOffset.UTC));
        if (this.jdbc.update("update server_setting set setting_value = :value, updated_at = :now where name = "
                + "'agents.enabled'", parameters) == 0) {
            this.jdbc.update("insert into server_setting (name, setting_value, updated_at) values ('agents.enabled', "
                    + ":value, :now)", parameters);
        }
    }

    /**
     * Writes one listed scope on one line.
     *
     * @param scope the scope as served
     * @return module, scope, title and the values as id=name
     */
    @NotNull
    private static String scope(@NotNull final JsonNode scope) {
        final List<String> values = new ArrayList<>();
        for (final JsonNode value : scope.get("values")) {
            values.add(value.get("id").stringValue() + "=" + value.get("displayName").stringValue());
        }
        return scope.get("module").stringValue() + " " + scope.get("scope").stringValue() + " "
                + scope.get("title").stringValue() + " " + values;
    }

    /**
     * Replaces the agent connections with the in-memory store.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Doubles {

        /**
         * Creates the configuration.
         */
        Doubles() {
            // Nothing to initialize.
        }

        /**
         * The in-memory agent connections.
         *
         * @return the store
         */
        @Bean
        @Primary
        @NotNull
        InMemoryAgentConnections testConnections() {
            return new InMemoryAgentConnections();
        }
    }
}
