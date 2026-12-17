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
 * Tests that a check's message names another document only to readers who may read it: a hidden shelf named through
 * a mention reads as neutral words, and a problem whose mention is withheld does not appear at all, over the REST
 * list and the agents' problems tool alike.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ProblemMentionLeakTest {

    /**
     * Writes tool arguments.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The name of the hidden shelf.
     */
    private static final String VAULT = "Vault mq";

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
     * The visible note referring to the hidden shelf.
     */
    private String note;

    /**
     * Creates the test.
     */
    ProblemMentionLeakTest() {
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
     * Creates a hidden shelf keeping a secret and a rival, and a visible note referring to it.
     */
    @BeforeEach
    void setUp() {
        this.rig = new ProblemRig(this.port, this.checks);
        this.vault = this.rig.create("shelf", VAULT, true);
        this.note = this.rig.create("note", "Open note", false);
        this.rig.shelf(this.vault, List.of("secret", "rival"));
        this.rig.note(this.note, List.of(this.vault), List.of());
        this.rig.hide(true);
    }

    @Test
    @DisplayName("the owner reads the shelf's name in both messages")
    void ownerReadsNames() {
        final JsonNode problems = this.rig.problems(this.rig.owner).get("problems");
        assertThat(messages(problems)).containsExactlyInAnyOrder("keeps-secret Refers to " + VAULT + ", which keeps"
                + " a secret.", "rival-shelf " + VAULT + " is a rival of this note.");
        assertThat(german(problems)).containsExactlyInAnyOrder("keeps-secret Verweist auf " + VAULT + ", das ein "
                + "Geheimnis hütet.", "rival-shelf " + VAULT + " ist ein Rivale dieser Notiz.");
    }

    @Test
    @DisplayName("a person narrowed away from the shelf reads neutral words and never the withheld problem")
    void personReadsNeutralWords() {
        final JsonNode listing = this.rig.problems(this.rig.editor);
        assertThat(messages(listing.get("problems"))).containsExactly("keeps-secret Refers to a shelf, which keeps"
                + " a secret.");
        assertThat(german(listing.get("problems"))).containsExactly("keeps-secret Verweist auf a shelf, das ein "
                + "Geheimnis hütet.");
        assertThat(listing.toString()).doesNotContain(VAULT).doesNotContain(this.vault).doesNotContain("{shelf}")
                .doesNotContain("Rivale");
        final JsonNode one = this.rig.settled(this.rig.editor, this.rig.project + "/documents/" + this.note
                + "/problems");
        assertThat(one.toString()).doesNotContain(VAULT).doesNotContain("rival");
    }

    @Test
    @DisplayName("an agent of the narrowed person reads the same neutral words")
    void agentReadsNeutralWords() {
        AgentSignIn.agents(this.jdbc, true, false);
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(this.rig.projectId.toString(),
                Optional.empty(), Optional.empty(), Map.of(LedgerModule.ID.value(), new ModuleGrant(List.of(),
                List.of(Action.READ), Map.of(), false)), false)));
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(this.users
                .findByUsername(this.rig.editorName).orElseThrow().id(), "test-client", "Claude", "claude.ai",
                "Reader", false, AgentMode.ACCEPT_ALL, grant));
        final Actor agent = new Actor(this.users.findByUsername(this.rig.editorName).orElseThrow(),
                new AgentRef(connection.id(), "Reader", false, "test-client", null));
        this.rig.problems(this.rig.owner);

        final ToolOutcome all = this.dispatcher.call(agent, "problems_read", JSON.valueToTree(Map.of("project",
                this.rig.projectId.toString())), () -> false);
        assertThat(all.error()).as(all.text()).isFalse();
        final String told = all.text() + all.structured();
        assertThat(told).doesNotContain(VAULT).doesNotContain(this.vault).doesNotContain("rival")
                .contains("Refers to a shelf, which keeps a secret.");
    }

    /**
     * Returns the code and message of each problem the ledger's checks found.
     *
     * @param problems the listed problems
     * @return each as code, space, message
     */
    @NotNull
    private static List<String> messages(@NotNull final JsonNode problems) {
        return problems.valueStream().filter(item -> !item.get("source").stringValue().equals("core"))
                .map(item -> item.get("code").stringValue() + " " + item.get("message").stringValue()).toList();
    }

    /**
     * Returns the code and German message of each problem the ledger's checks found.
     *
     * @param problems the listed problems
     * @return each as code, space, German message
     */
    @NotNull
    private static List<String> german(@NotNull final JsonNode problems) {
        return problems.valueStream().filter(item -> !item.get("source").stringValue().equals("core"))
                .map(item -> item.get("code").stringValue() + " " + item.get("translations").get("de").stringValue())
                .toList();
    }
}
