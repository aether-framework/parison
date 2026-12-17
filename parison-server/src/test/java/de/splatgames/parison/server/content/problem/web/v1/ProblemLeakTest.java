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

package de.splatgames.parison.server.content.problem.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.problem.fixture.LedgerModule;
import de.splatgames.parison.server.content.problem.service.ProblemChecks;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

/**
 * Tests that the problems of documents a person or agent may not see never reach them: neither the problems found in
 * hidden documents nor the names or ids of hidden documents other documents point to.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ProblemLeakTest {

    /**
     * Writes tool arguments.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The name of the hidden shelf.
     */
    private static final String VAULT = "Vault zq";

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Runs the checks.
     */
    @Autowired
    private ProblemChecks checks;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Stores agent connections.
     */
    @Autowired
    private AgentConnections connections;

    /**
     * Calls agent tools.
     */
    @Autowired
    private ToolDispatcher dispatcher;

    /**
     * Writes settings.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The project.
     */
    private ProblemRig rig;

    /**
     * The hidden shelf.
     */
    private String vault;

    /**
     * The visible note pointing into the hidden shelf.
     */
    private String note;

    /**
     * Creates the test.
     */
    ProblemLeakTest() {
    }

    /**
     * Points the server at the ledger module.
     *
     * @param registry the property registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", () -> ProblemRig.modulesDirectory().toString());
    }

    /**
     * Creates a hidden shelf with a problem of its own, and a visible note pointing at it, at an item it holds and at
     * one it does not.
     */
    @BeforeEach
    void setUp() {
        this.rig = new ProblemRig(this.port, this.checks);
        this.vault = this.rig.create("shelf", VAULT, true);
        this.note = this.rig.create("note", "Open note", false);
        this.rig.shelf(this.vault, List.of("gem", "bad"));
        this.rig.note(this.note, List.of(this.vault), List.of(List.of(this.vault, "gem"),
                List.of(this.vault, "gone")));
        this.rig.hide(true);
    }

    @Test
    @DisplayName("the owner sees everything, the hidden shelf's name included")
    void ownerSeesAll() {
        final JsonNode problems = this.rig.problems(this.rig.owner).get("problems");
        assertThat(problems.valueStream().map(item -> item.get("code").stringValue()).sorted().toList())
                .containsExactly("bad-item", "missing-element");
        assertThat(problems.toString()).contains(VAULT);
    }

    @Test
    @DisplayName("a person narrowed away from a shelf sees only that something is missing")
    void personSeesNothingHidden() {
        final JsonNode listing = this.rig.problems(this.rig.editor);
        assertThat(listing.get("problems").valueStream().map(item -> item.get("documentId").stringValue() + " "
                + item.get("code").stringValue()).toList()).containsExactly(this.note + " missing-target",
                this.note + " missing-target", this.note + " missing-target");
        assertThat(listing.toString()).doesNotContain(this.vault).doesNotContain(VAULT).doesNotContain("gone")
                .doesNotContain("gem");

        final JsonNode one = this.rig.settled(this.rig.editor, this.rig.project + "/documents/" + this.note
                + "/problems");
        assertThat(one.get("problems")).hasSize(3);
        final HttpTestClient.Answer hidden = this.rig.editor.send("GET", this.rig.project + "/documents/"
                + this.vault + "/problems", null);
        assertThat(hidden.status()).isEqualTo(404);
        assertThat(hidden.body()).doesNotContain(VAULT);
    }

    @Test
    @DisplayName("a person who is no member learns nothing of the project's problems")
    void strangerSeesNothing() {
        final HttpTestClient stranger = this.rig.owner.createUser(this.port, "strng" + this.vault.substring(0, 6));
        assertThat(stranger.send("GET", this.rig.project + "/problems", null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("an agent of the narrowed person reads the same problems and nothing of the hidden shelf")
    void agentSeesNothingHidden() {
        AgentSignIn.agents(this.jdbc, true, false);
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(this.rig.projectId.toString(),
                Optional.empty(), Optional.empty(), Map.of(LedgerModule.ID.value(), new ModuleGrant(List.of(),
                List.of(Action.READ), Map.of(), false)), false)));
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(this.users
                .findByUsername(this.rig.editorName).orElseThrow().id(), "test-client", "Claude", "claude.ai",
                "Reader", false, AgentMode.ACCEPT_ALL, grant));
        final Actor agent = new Actor(this.users.findByUsername(this.rig.editorName).orElseThrow(),
                new AgentRef(connection.id(), "Reader", false, "test-client", null));
        this.rig.await();

        final ToolOutcome all = this.dispatcher.call(agent, "problems_read", JSON.valueToTree(Map.of("project",
                this.rig.projectId.toString())), () -> false);
        assertThat(all.error()).as(all.text()).isFalse();
        final String told = all.text() + all.structured();
        assertThat(told).doesNotContain(this.vault).doesNotContain(VAULT).doesNotContain("gone");
        assertThat(all.structured().get("problems")).hasSize(3);

        final ToolOutcome hidden = this.dispatcher.call(agent, "problems_read", JSON.valueToTree(Map.of("project",
                this.rig.projectId.toString(), "document", this.vault)), () -> false);
        assertThat(hidden.error()).isTrue();
        assertThat(hidden.text() + hidden.structured()).doesNotContain(VAULT);
    }
}
