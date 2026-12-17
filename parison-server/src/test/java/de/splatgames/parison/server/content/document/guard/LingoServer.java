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

package de.splatgames.parison.server.content.document.guard;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.guard.lingo.LingoModule;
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
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
 * A server with the {@link LingoModule} fixture installed, and the people, projects and agents the guard's tests
 * work with: an owner, a translator who is an editor, and an agent of the translator.
 *
 * <p>Every test class that extends it shares one server. Each test gets its own people and project, named after a
 * fresh run id, so tests never see each other's data.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = {ParisonServerApplication.class, LingoServer.Doubles.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
abstract class LingoServer {

    /**
     * The directory of the module jar.
     */
    @NotNull
    private static final Path MODULES = LingoJar.build("lingo-modules");

    /**
     * The module's definition, for encoding content.
     */
    @NotNull
    static final ModuleDefinition LINGO = ModuleDefinition.of(new LingoModule());

    /**
     * The port of the running server.
     */
    @LocalServerPort
    int port;

    /**
     * Finds accounts.
     */
    @Autowired
    UserRepository users;

    /**
     * Writes the server's agent switch.
     */
    @Autowired
    NamedParameterJdbcTemplate jdbc;

    /**
     * The connections agents act through.
     */
    @Autowired
    InMemoryAgentConnections connections;

    /**
     * The fresh suffix of this test's names.
     */
    String run;

    /**
     * The owner's browser.
     */
    HttpTestClient owner;

    /**
     * The translator's browser.
     */
    HttpTestClient translator;

    /**
     * The project's path, {@code /api/v1/projects/<id>}.
     */
    String project;

    /**
     * The project's id.
     */
    UUID projectId;

    /**
     * Creates the subclass.
     */
    LingoServer() {
        // The fields are set by Spring and by start().
    }

    /**
     * Points the server at the module jar.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates the owner, the translator as an editor and a project with the module turned on, and switches agents on.
     */
    void start() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "olga" + this.run);
        this.translator = admin.createUser(this.port, "aiko" + this.run);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Sonnenbach "
                + this.run))).location();
        this.projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        assertThat(this.owner.send("PUT", this.project + "/modules/" + LingoModule.ID.value(), null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/aiko" + this.run, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
        this.agents(true);
    }

    /**
     * Returns the owner's account.
     *
     * @return the account
     */
    @NotNull
    UserEntity olga() {
        return this.users.findByUsername("olga" + this.run).orElseThrow();
    }

    /**
     * Returns the translator's account.
     *
     * @return the account
     */
    @NotNull
    UserEntity aiko() {
        return this.users.findByUsername("aiko" + this.run).orElseThrow();
    }

    /**
     * Narrows the translator to some languages, or lifts the narrowing.
     *
     * @param languages the languages she may change, or {@code null} to lift the rule
     */
    void narrow(@Nullable final List<String> languages) {
        final String path = this.project + "/rules/members/aiko" + this.run + "/modules/" + LingoModule.ID.value()
                + "/scopes/language";
        final int status = languages == null ? this.owner.send("DELETE", path, null).status()
                : this.owner.send("PUT", path, HttpTestClient.json(Map.of("values", languages))).status();
        assertThat(status).as("setting the scope rule").isEqualTo(204);
    }

    /**
     * Sets the translator's access to the module.
     *
     * @param access NONE, READ or CHANGE
     */
    void module(@NotNull final String access) {
        assertThat(this.owner.send("PUT", this.project + "/rules/members/aiko" + this.run + "/modules/"
                + LingoModule.ID.value(), HttpTestClient.json(Map.of("access", access))).status())
                .as("setting the module rule").isEqualTo(204);
    }

    /**
     * Connects an agent of the translator to the project, with a grant of the module that may change some languages.
     *
     * @param languages the languages the grant allows, or {@code null} for every language
     * @return the agent acting for the translator
     */
    @NotNull
    Actor agent(@Nullable final List<String> languages) {
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(this.projectId.toString(),
                Optional.empty(), Optional.empty(), Map.of(LingoModule.ID.value(), new ModuleGrant(List.of(),
                List.of(Action.READ, Action.ADD, Action.CHANGE, Action.COMMENT), languages == null ? Map.of()
                : Map.of("language", languages), false)), false)));
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(this.aiko().id(),
                AgentFixtures.CLIENT_ID, "Claude", "claude.ai", "Claude", false, AgentMode.ACCEPT_ALL, grant));
        return new Actor(this.aiko(), new AgentRef(connection.id(), "Claude", false, AgentFixtures.CLIENT_ID,
                UUID.randomUUID()));
    }

    /**
     * Switches agents on or off for the whole server.
     *
     * @param on whether agents may act
     */
    void agents(final boolean on) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("value", Boolean.toString(on))
                .addValue("now", OffsetDateTime.now(ZoneOffset.UTC));
        if (this.jdbc.update("update server_setting set setting_value = :value, updated_at = :now where name = "
                + "'agents.enabled'", parameters) == 0) {
            this.jdbc.update("insert into server_setting (name, setting_value, updated_at) values ('agents.enabled', "
                    + ":value, :now)", parameters);
        }
    }

    /**
     * Encodes a table.
     *
     * @param table the table
     * @return its content
     */
    @NotNull
    static JsonNode content(@NotNull final LingoModule.Table table) {
        return LINGO.document(LingoModule.TABLES).orElseThrow().codec().encodeStart(JsonNodeOps.INSTANCE, table)
                .getOrThrow(message -> new IllegalStateException("The table cannot be encoded: " + message));
    }

    /**
     * Builds a table of entries {@code e0}, {@code e1}, ... with one text per language each.
     *
     * @param title   the title
     * @param entries per entry, the text per language
     * @return the table
     */
    @NotNull
    @SafeVarargs
    static LingoModule.Table table(@NotNull final String title, @NotNull final Map<String, String>... entries) {
        final List<LingoModule.Entry> list = new ArrayList<>();
        for (int index = 0; index < entries.length; index++) {
            list.add(new LingoModule.Entry("e" + index, new LinkedHashMap<>(entries[index])));
        }
        return new LingoModule.Table(title, list);
    }

    /**
     * Replaces the agent connections with an in-memory store the tests fill.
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
         * Returns the connection store.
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
