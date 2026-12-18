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

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks what an attacker who reads the database or replays an old token gets, and that an agent's work is attributed
 * and its grant stays inside its person's projects: tokens stored only as hashes, a rotated refresh token that comes
 * back ending the whole sign-in, the agent carried into every write of a call, and grants of projects the person cannot
 * reach refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(AgentSignIn.Beans.class)
final class AgentSignInHardeningTest {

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
     * Reads and changes stored sign-ins.
     */
    @Autowired
    private OAuth2AuthorizationService authorizations;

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
    @DisplayName("a call at the agents' endpoint acts as the agent: every write it makes carries the connection")
    void writesCarryTheAgent() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);

        final JsonNode answer = this.rig.mcp(tokens.access()).tree();

        final String connection = answer.get("connection").stringValue();
        assertThat(answer.get("actorAgent").stringValue()).isEqualTo(connection);
        assertThat(answer.get("attribution").stringValue()).isEqualTo(connection);
    }

    @Test
    @DisplayName("the database never holds a usable code, access token or refresh token, before or after refreshing")
    void tokensStoredAsHashes() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final String verifier = AgentSignIn.verifier();
        final String code = AgentSignIn.query(this.rig.authorize(browser, clientId, AgentSignIn.CLAUDE_CALLBACK,
                verifier)).get("code");
        final List<String> secrets = new ArrayList<>(List.of(code));
        assertThat(this.stored()).doesNotContain(code);

        final JsonNode first = AgentSignIn.json(this.rig.token(clientId, code, AgentSignIn.CLAUDE_CALLBACK,
                verifier, this.rig.resource()));
        secrets.add(first.get("access_token").stringValue());
        secrets.add(first.get("refresh_token").stringValue());
        final JsonNode second = AgentSignIn.json(this.rig.refresh(clientId, first.get("refresh_token").stringValue(),
                null));
        secrets.add(second.get("access_token").stringValue());
        secrets.add(second.get("refresh_token").stringValue());

        final String stored = this.stored();
        for (final String secret : secrets) {
            assertThat(stored).doesNotContain(secret).doesNotContain(secret.substring(7));
        }
        assertThat(this.rig.mcp(second.get("access_token").stringValue()).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a rotated refresh token that comes back ends the whole sign-in, the newest tokens included")
    void refreshReuseEndsTheSignIn() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);
        final JsonNode rotated = AgentSignIn.json(this.rig.refresh(tokens.clientId(), tokens.refresh(), null));
        final String access = rotated.get("access_token").stringValue();
        final String refresh = rotated.get("refresh_token").stringValue();
        assertThat(this.rig.mcp(access).status()).isEqualTo(200);

        final HttpResponse<byte[]> replayed = this.rig.refresh(tokens.clientId(), tokens.refresh(), null);

        assertThat(replayed.statusCode()).isEqualTo(400);
        assertThat(AgentSignIn.json(replayed).get("error").stringValue()).isEqualTo("invalid_grant");
        assertThat(this.rig.mcp(access).status()).isEqualTo(401);
        assertThat(this.rig.refresh(tokens.clientId(), refresh, null).statusCode()).isEqualTo(400);
        assertThat(this.kinds()).contains("AGENT_SIGN_IN_ENDED");
    }

    @Test
    @DisplayName("a token hash read from the database is refused wherever its token would be accepted")
    void storedHashesOpenNothing() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);
        final Map<String, Object> row = this.jdbc.sql("SELECT a.refresh_token_value, a.access_token_value FROM "
                + "oauth2_authorization a JOIN oauth2_registered_client c ON c.id = a.registered_client_id WHERE "
                + "c.client_id = :client AND a.refresh_token_value IS NOT NULL").param("client", tokens.clientId())
                .query().singleRow();
        final String refreshHash = text(row.get("refresh_token_value"));
        final String accessHash = text(row.get("access_token_value"));
        assertThat(refreshHash).startsWith("sha256:").isNotEqualTo(tokens.refresh());

        for (final String presented : List.of(refreshHash, AgentEndpoints.REFRESH_TOKEN_PREFIX + refreshHash,
                accessHash)) {
            final HttpResponse<byte[]> answer = this.rig.refresh(tokens.clientId(), presented, null);
            assertThat(answer.statusCode()).as(presented).isEqualTo(400);
        }
        for (final String presented : List.of(accessHash, AgentEndpoints.ACCESS_TOKEN_PREFIX + accessHash)) {
            assertThat(this.rig.mcp(presented).status()).as(presented).isEqualTo(401);
        }
        assertThat(this.rig.mcp(tokens.access()).status()).as("the sign-in itself still works").isEqualTo(200);
        assertThat(this.rig.refresh(tokens.clientId(), tokens.refresh(), null).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("refreshes racing with one refresh token never both win: the sign-in ends, as for a replay")
    void racingRefreshesEndTheSignIn() throws Exception {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final int racers = 4;
        final ExecutorService pool = Executors.newFixedThreadPool(racers);
        try {
            for (int round = 0; round < 4; round++) {
                final AgentSignIn.Tokens tokens = this.rig.connect(browser);
                final CyclicBarrier start = new CyclicBarrier(racers);
                final List<Future<HttpResponse<byte[]>>> answers = new ArrayList<>();
                for (int racer = 0; racer < racers; racer++) {
                    answers.add(pool.submit(() -> {
                        start.await(Patience.seconds(10), TimeUnit.SECONDS);
                        return this.rig.refresh(tokens.clientId(), tokens.refresh(), null);
                    }));
                }
                final List<JsonNode> won = new ArrayList<>();
                for (final Future<HttpResponse<byte[]>> answer : answers) {
                    final HttpResponse<byte[]> response = answer.get(Patience.seconds(30), TimeUnit.SECONDS);
                    if (response.statusCode() == 200) {
                        won.add(AgentSignIn.json(response));
                    } else {
                        assertThat(response.statusCode()).isEqualTo(400);
                    }
                }

                assertThat(won).as("round %s: at most one refresh wins", round).hasSizeLessThanOrEqualTo(1);
                for (final JsonNode winner : won) {
                    assertThat(this.rig.mcp(winner.get("access_token").stringValue()).status())
                            .as("round %s: the losers ended the sign-in, the winner's tokens included", round)
                            .isEqualTo(401);
                    assertThat(this.rig.refresh(tokens.clientId(), winner.get("refresh_token").stringValue(), null)
                            .statusCode()).isEqualTo(400);
                }
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("consent refuses a grant of a project the person cannot reach, and admits one of their own")
    void grantsStayInsideThePersonsProjects() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient ines = admin.createUser(this.port, "ines" + UUID.randomUUID().toString().substring(0, 6));
        final UUID foreign = UUID.fromString(admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of(
                "name", "Not hers"))).tree().get("id").stringValue());
        final UUID own = UUID.fromString(ines.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of(
                "name", "Hers"))).tree().get("id").stringValue());
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);

        for (final UUID project : List.of(foreign, UUID.randomUUID())) {
            final HttpTestClient.Answer refused = ines.send("POST", "/api/v1/agents/consent", this.answer(
                    this.state(ines, clientId), AgentFixtures.grant(project, "translation", Action.READ)));
            assertThat(refused.status()).as(project.toString()).isEqualTo(422);
            assertThat(refused.body()).doesNotContain("Not hers");
        }
        assertThat(ines.send("POST", "/api/v1/agents/consent", this.answer(this.state(ines, clientId),
                AgentFixtures.grant(own, "translation", Action.READ))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a refused token at the agents' endpoint is written to the security log, never the token itself")
    void refusedTokensLogged() {
        final String token = "mcp_at_" + "Z".repeat(43);
        for (int round = 0; round < 3; round++) {
            assertThat(this.rig.mcp(token).status()).isEqualTo(401);
        }

        assertThat(this.kinds()).contains("AGENT_TOKEN_REFUSED");
        assertThat(this.jdbc.sql("SELECT via FROM security_event WHERE kind = 'AGENT_TOKEN_REFUSED'")
                .query(String.class).list()).as("refused at the agents' endpoint, not in a browser").isNotEmpty()
                .containsOnly("AGENT");
        assertThat(this.jdbc.sql("SELECT details FROM security_event").query(String.class).list())
                .noneMatch(details -> details.contains(token) || details.contains("ZZZZZZZZ"));
    }

    @Test
    @DisplayName("a token works at once even if the server's clock was set back after it was issued")
    void tokenWorksAfterTheClockWasSetBack() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);
        final OAuth2Authorization signIn = this.authorizations.findByToken(tokens.access(),
                OAuth2TokenType.ACCESS_TOKEN);
        assertThat(signIn).isNotNull();
        final OAuth2Authorization.Token<OAuth2AccessToken> access = signIn.getAccessToken();
        final Map<String, Object> claims = new HashMap<>(access.getClaims());
        // Seen from a clock that was set back by a minute, the token was issued a minute from now.
        final Instant ahead = Instant.now().plus(Duration.ofMinutes(1));
        claims.put("iat", ahead);
        claims.put("nbf", ahead);
        this.authorizations.save(OAuth2Authorization.from(signIn).token(access.getToken(), metadata ->
                metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME, claims)).build());

        final HttpTestClient.Answer answer = this.rig.mcp(tokens.access());

        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    }

    /**
     * Starts a sign-in and returns its state.
     *
     * @param browser  the person's browser
     * @param clientId the client
     * @return the server's state
     */
    @NotNull
    private String state(@NotNull final HttpTestClient browser, @NotNull final String clientId) {
        return AgentSignIn.query(AgentSignIn.location(AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of())))).get("state");
    }

    /**
     * Writes a consent answer with a grant.
     *
     * @param state the server's state
     * @param grant the grant
     * @return the JSON body
     */
    @NotNull
    private String answer(@NotNull final String state, @NotNull final ConnectionGrant grant) {
        final JsonNode json = ConnectionGrant.CODEC.encodeStart(JsonNodeOps.INSTANCE, grant)
                .getOrThrow(AssertionError::new);
        return HttpTestClient.json(Map.of("state", state, "name", "Claude", "ownParticipant", false, "mode",
                "ACCEPT_ALL", "grant", json));
    }

    /**
     * Returns the kinds of the security log's entries.
     *
     * @return the kinds
     */
    @NotNull
    private List<String> kinds() {
        return this.jdbc.sql("SELECT kind FROM security_event").query(String.class).list();
    }

    /**
     * Returns everything the authorization tables hold, as text.
     *
     * @return every value of every row, joined
     */
    @NotNull
    private String stored() {
        final StringBuilder all = new StringBuilder();
        for (final String table : List.of("oauth2_authorization", "oauth2_registered_client")) {
            for (final Map<String, Object> row : this.jdbc.sql("SELECT * FROM " + table).query().listOfRows()) {
                row.values().forEach(value -> all.append(text(value)).append('\n'));
            }
        }
        return all.toString();
    }

    /**
     * Turns a column's value into text, whatever type the database answered with.
     *
     * @param value the value
     * @return the text
     */
    @NotNull
    private static String text(@Nullable final Object value) {
        try {
            if (value instanceof final byte[] bytes) {
                return new String(bytes, StandardCharsets.UTF_8);
            }
            if (value instanceof final Blob blob) {
                return new String(blob.getBytes(1, (int) blob.length()), StandardCharsets.UTF_8);
            }
            if (value instanceof final Clob clob) {
                return clob.getSubString(1, (int) clob.length());
            }
        } catch (final SQLException exception) {
            throw new IllegalStateException(exception);
        }
        return String.valueOf(value);
    }
}
