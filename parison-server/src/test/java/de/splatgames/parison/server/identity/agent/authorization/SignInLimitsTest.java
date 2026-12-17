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

package de.splatgames.parison.server.identity.agent.authorization;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.identity.agent.authorization.cleanup.SignInCleanup;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks that nobody can fill the server with registrations, waiting sign-ins or security log entries: registrations
 * are limited per address, a person keeps a bounded number of waiting sign-ins, refusals are logged once per window,
 * and the cleanup removes what nobody can use any more.
 *
 * <p>The server runs with small limits of its own, so the tests reach them quickly. The registration limit is shared
 * by every test of the class, so the test that exhausts it runs last.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"parison.agents.registrations-per-hour=5", "parison.agents.pending-sign-ins-per-person=3"})
@ActiveProfiles("test")
@Import(AgentSignIn.Beans.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
final class SignInLimitsTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads the database directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Removes what nobody can use any more.
     */
    @Autowired
    private SignInCleanup cleanup;

    /**
     * The rig that signs agents in.
     */
    private AgentSignIn rig;

    /**
     * Switches agents on and creates the rig.
     */
    @BeforeEach
    void agentsOn() {
        AgentSignIn.agents(this.jdbc, true, true);
        this.rig = new AgentSignIn(this.port);
    }

    @Test
    @Order(Integer.MAX_VALUE)
    @DisplayName("registrations from one address are limited per hour, answered 429, and logged once")
    void registrationsLimited() {
        HttpTestClient.Answer last = null;
        for (int round = 0; round < 7; round++) {
            last = this.rig.register("Flood " + round, AgentSignIn.CLAUDE_CALLBACK);
            if (last.status() == 429) {
                break;
            }
            assertThat(last.status()).isEqualTo(201);
        }
        assertThat(last).isNotNull();
        assertThat(last.status()).isEqualTo(429);
        for (int round = 0; round < 10; round++) {
            assertThat(this.rig.register("Flood", AgentSignIn.CLAUDE_CALLBACK).status()).isEqualTo(429);
        }

        final String client = HttpTestClient.json(Map.of("client_name", "Flood", "redirect_uris",
                List.of(AgentSignIn.CLAUDE_CALLBACK), "token_endpoint_auth_method", "none"));
        for (final String path : List.of("/oauth2/%72egister", "/%6fauth2/register")) {
            assertThat(new HttpTestClient(this.port).send("POST", path, client).status())
                    .as("the limit holds however the path is written: " + path).isEqualTo(429);
        }
        assertThat(this.count("AGENT_REGISTRATION_REFUSED")).isEqualTo(1);
    }

    @Test
    @DisplayName("refused tokens are logged once per address and window, however many arrive")
    void refusalsLoggedOnce() {
        for (int round = 0; round < 30; round++) {
            assertThat(this.rig.mcp("mcp_at_" + round + "x".repeat(40)).status()).isEqualTo(401);
        }

        assertThat(this.count("AGENT_TOKEN_REFUSED")).isEqualTo(1);
    }

    @Test
    @DisplayName("a person keeps only the newest waiting sign-ins; older ones end")
    void waitingSignInsBounded() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final List<String> states = new ArrayList<>();
        for (int round = 0; round < 5; round++) {
            states.add(AgentSignIn.query(AgentSignIn.location(AgentSignIn.get(browser, this.rig.authorizePath(
                    clientId, AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of())))).get("state"));
        }

        assertThat(AgentSignIn.describe(browser, states.get(0)).status()).isEqualTo(404);
        assertThat(AgentSignIn.describe(browser, states.get(1)).status()).isEqualTo(404);
        for (final String state : states.subList(2, 5)) {
            assertThat(AgentSignIn.describe(browser, state).status()).isEqualTo(200);
        }
    }

    @Test
    @DisplayName("the cleanup ends abandoned sign-ins, then dead sign-ins and clients nobody uses, never a live one")
    void cleanupRemovesTheUnused() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final String unused = this.rig.registered("Never used", AgentSignIn.CLAUDE_CALLBACK);
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);
        final String abandoned = AgentSignIn.query(AgentSignIn.location(AgentSignIn.get(browser,
                this.rig.authorizePath(tokens.clientId(), AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(),
                        Map.of())))).get("state");
        final Instant now = Instant.now();

        this.cleanup.clean(now.plus(Duration.ofHours(2)));

        assertThat(AgentSignIn.describe(browser, abandoned).status()).isEqualTo(404);
        assertThat(this.clients(unused)).isEqualTo(1);
        assertThat(this.rig.refresh(tokens.clientId(), tokens.refresh(), null).statusCode()).isEqualTo(200);

        this.cleanup.clean(now.plus(Duration.ofDays(31)));

        assertThat(this.clients(unused)).isZero();
        assertThat(this.clients(tokens.clientId())).isZero();
        assertThat(this.jdbc.sql("SELECT COUNT(*) FROM oauth2_authorization").query(Integer.class).single())
                .isZero();
    }

    /**
     * Counts the security log's entries of a kind.
     *
     * @param kind the kind
     * @return the count
     */
    private int count(@NotNull final String kind) {
        return this.jdbc.sql("SELECT COUNT(*) FROM security_event WHERE kind = :kind").param("kind", kind)
                .query(Integer.class).single();
    }

    /**
     * Counts the registered clients with an id.
     *
     * @param clientId the client id
     * @return {@code 1} or {@code 0}
     */
    private int clients(@NotNull final String clientId) {
        return this.jdbc.sql("SELECT COUNT(*) FROM oauth2_registered_client WHERE client_id = :id")
                .param("id", clientId).query(Integer.class).single();
    }
}
