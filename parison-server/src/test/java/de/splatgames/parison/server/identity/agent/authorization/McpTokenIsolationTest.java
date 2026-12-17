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
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.testing.InMemoryConnectionKeys;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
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

/**
 * Checks that every credential works only where it belongs: agent tokens and connection keys only at the agents'
 * endpoint and only while everything behind them still holds, cookies and personal API tokens never there.
 *
 * <p>Each case is a failure path a leaked or stale credential would take: no credential, a browser session, a
 * personal token, a refresh token used as an access token, an expired token, a token bound to another resource, a
 * token in the address, a revoked connection, a disabled person, agents switched off, a revoked key and keys switched
 * off. Every refusal at the agents' endpoint is a {@code 401} that names the protected resource's metadata, so a
 * client knows where to sign in again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(AgentSignIn.Beans.class)
final class McpTokenIsolationTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Writes settings and changes rows directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The connections, in memory.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The connection keys, in memory.
     */
    @Autowired
    private InMemoryConnectionKeys keys;

    /**
     * The authorizations the server keeps tokens in.
     */
    @Autowired
    private OAuth2AuthorizationService authorizations;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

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
    @DisplayName("without a credential the agents' endpoint answers 401 and names the resource metadata")
    void noCredential() {
        final HttpResponse<byte[]> answer = new HttpTestClient(this.port).fetch("POST", "/mcp", "{}", Map.of());

        assertThat(answer.statusCode()).isEqualTo(401);
        assertThat(answer.headers().firstValue("WWW-Authenticate")).hasValue("Bearer resource_metadata=\""
                + this.rig.origin() + "/.well-known/oauth-protected-resource/mcp\"");
    }

    @Test
    @DisplayName("a signed-in browser's session cookie never reaches the agents' endpoint")
    void cookieRefused() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(browser.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);

        assertThat(browser.fetch("POST", "/mcp", "{}", Map.of()).statusCode()).isEqualTo(401);
        assertThat(browser.fetch("GET", "/mcp", null, Map.of()).statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("a personal API token works on the API and never at the agents' endpoint")
    void personalTokenRefused() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final String token = browser.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().get("text").stringValue();
        assertThat(HttpTestClient.withToken(this.port, token).send("GET", "/api/v1/projects", null).status())
                .isEqualTo(200);

        final HttpTestClient.Answer refused = this.rig.mcp(token);

        assertThat(refused.status()).isEqualTo(401);
        assertThat(this.challenge(token)).contains("error=\"invalid_token\"");
    }

    @Test
    @DisplayName("an agent's access token works at the agents' endpoint as its person and connection, never on the API")
    void accessTokenOnlyAtTheEndpoint() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);
        assertThat(tokens.access()).startsWith("mcp_at_");
        assertThat(tokens.refresh()).startsWith("mcp_rt_");

        final HttpTestClient.Answer accepted = this.rig.mcp(tokens.access());
        assertThat(accepted.status()).isEqualTo(200);
        assertThat(accepted.tree().get("person").stringValue()).isEqualTo("admin");
        assertThat(accepted.tree().get("agent").stringValue()).isEqualTo("Claude");
        final UUID connection = UUID.fromString(accepted.tree().get("connection").stringValue());
        assertThat(this.connections.find(connection)).isPresent();

        for (final String path : List.of("/api/v1/projects", "/api/v1/me/tokens", "/api/v1/server/settings")) {
            assertThat(HttpTestClient.withToken(this.port, tokens.access()).send("GET", path, null).status())
                    .as(path).isEqualTo(401);
        }
        assertThat(HttpTestClient.withToken(this.port, tokens.access()).send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Taken over"))).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a refresh token, a made-up token and a token of another kind are no access tokens")
    void otherTokensRefused() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);

        assertThat(this.rig.mcp(tokens.refresh()).status()).isEqualTo(401);
        assertThat(this.rig.mcp("mcp_at_" + "A".repeat(43)).status()).isEqualTo(401);
        assertThat(this.rig.mcp("mcp_key_" + "A".repeat(43)).status()).isEqualTo(401);
        assertThat(this.rig.mcp(tokens.access() + "x").status()).isEqualTo(401);
        assertThat(this.rig.mcp(tokens.access().substring("mcp_at_".length())).status()).isEqualTo(401);
        assertThat(this.rig.mcp("").status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a token in the address is never read")
    void tokenInQueryRefused() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);

        assertThat(new HttpTestClient(this.port).fetch("POST", "/mcp?access_token=" + tokens.access(), "{}",
                Map.of()).statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("an expired access token is refused")
    void expiredRefused() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);
        final Instant now = Instant.now();

        final String stale = this.replaceAccessToken(tokens.access(), now.minus(Duration.ofHours(2)),
                now.minus(Duration.ofHours(1)), this.rig.resource());

        assertThat(this.rig.mcp(stale).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a token bound to another resource is refused, even when everything else about it holds")
    void wrongAudienceRefused() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);
        final Instant now = Instant.now();

        final String foreign = this.replaceAccessToken(tokens.access(), now, now.plus(Duration.ofHours(1)),
                "https://other.example.com/mcp");
        assertThat(this.rig.mcp(foreign).status()).isEqualTo(401);

        final String root = this.replaceAccessToken(foreign, now, now.plus(Duration.ofHours(1)), this.rig.origin());
        assertThat(this.rig.mcp(root).status()).isEqualTo(401);

        final String right = this.replaceAccessToken(root, now, now.plus(Duration.ofHours(1)), this.rig.resource());
        assertThat(this.rig.mcp(right).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a revoked connection stops at its very next call, and its refresh token gets no new access token")
    void revokedConnectionStops() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);
        final HttpTestClient.Answer first = this.rig.mcp(tokens.access());
        assertThat(first.status()).isEqualTo(200);

        this.connections.revokeNow(UUID.fromString(first.tree().get("connection").stringValue()));

        assertThat(this.rig.mcp(tokens.access()).status()).isEqualTo(401);
        final HttpResponse<byte[]> refreshed = this.rig.refresh(tokens.clientId(), tokens.refresh(),
                this.rig.resource());
        assertThat(refreshed.statusCode()).isEqualTo(400);
        assertThat(AgentSignIn.json(refreshed).get("error").stringValue()).isEqualTo("invalid_grant");
    }

    @Test
    @DisplayName("a disabled person's agent stops at its next call")
    void disabledPersonStops() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient ines = admin.createUser(this.port, "ines");
        final AgentSignIn.Tokens tokens = this.rig.connect(ines);
        assertThat(this.rig.mcp(tokens.access()).status()).isEqualTo(200);

        this.jdbc.sql("UPDATE app_user SET state = 'DISABLED' WHERE username = 'ines'").update();

        assertThat(this.rig.mcp(tokens.access()).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("switching agents off for the installation stops every agent at its next call")
    void agentsOffStops() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);
        assertThat(this.rig.mcp(tokens.access()).status()).isEqualTo(200);

        AgentSignIn.agents(this.jdbc, false, true);

        assertThat(this.rig.mcp(tokens.access()).status()).isEqualTo(401);
        AgentSignIn.agents(this.jdbc, true, true);
        assertThat(this.rig.mcp(tokens.access()).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a connection key works at the agents' endpoint until it or its connection is revoked or keys are off")
    void connectionKeys() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(browser.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(
                this.users.findByUsername("admin").orElseThrow().id(), "script", "CI script", "localhost",
                "Nightly import", false, AgentMode.ACCEPT_ALL, ConnectionGrant.none()));
        final Actor admin = Actor.of(this.users.findByUsername("admin").orElseThrow());
        final String secret = this.keys.issue(admin, connection.id(), Duration.ofDays(90)).secret();
        final String other = this.keys.issue(admin, connection.id(), Duration.ofDays(90)).secret();

        final HttpTestClient.Answer accepted = this.rig.mcp(secret);
        assertThat(accepted.status()).isEqualTo(200);
        assertThat(accepted.tree().get("agent").stringValue()).isEqualTo("Nightly import");
        assertThat(HttpTestClient.withToken(this.port, secret).send("GET", "/api/v1/projects", null).status())
                .isEqualTo(401);

        this.keys.revoke(admin, this.keys.of(connection.id()).stream()
                .filter(key -> secret.startsWith(key.hint())).findFirst().orElseThrow().id());
        assertThat(this.rig.mcp(secret).status()).isEqualTo(401);
        assertThat(this.rig.mcp(other).status()).isEqualTo(200);

        this.keys.switchOff();
        assertThat(this.rig.mcp(other).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a key of a revoked connection is refused")
    void keyOfRevokedConnection() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(browser.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(
                this.users.findByUsername("admin").orElseThrow().id(), "script", "CI script", "localhost",
                "Nightly import", false, AgentMode.ACCEPT_ALL, ConnectionGrant.none()));
        final Actor admin = Actor.of(this.users.findByUsername("admin").orElseThrow());
        final String secret = this.keys.issue(admin, connection.id(), Duration.ofDays(90)).secret();
        assertThat(this.rig.mcp(secret).status()).isEqualTo(200);

        this.connections.revokeNow(connection.id());

        assertThat(this.rig.mcp(secret).status()).isEqualTo(401);
    }

    /**
     * Replaces an authorization's access token by one with the given times and audience, stored the way the server
     * stores its own.
     *
     * @param current  the current access token
     * @param issued   when the new token was issued
     * @param expires  when it expires
     * @param audience the resource it is bound to
     * @return the new token's value
     */
    @NotNull
    private String replaceAccessToken(@NotNull final String current,
                                      @NotNull final Instant issued,
                                      @NotNull final Instant expires,
                                      @NotNull final String audience) {
        final OAuth2Authorization authorization = Objects.requireNonNull(this.authorizations.findByToken(current,
                OAuth2TokenType.ACCESS_TOKEN), "authorization");
        final String value = "mcp_at_" + UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");
        final OAuth2Authorization.Token<OAuth2AccessToken> old = Objects.requireNonNull(
                authorization.getAccessToken(), "access token");
        final Map<String, Object> claims = new HashMap<>(Objects.requireNonNull(old.getClaims(),
                "claims"));
        claims.put("aud", Collections.singletonList(audience));
        claims.put("iat", issued);
        claims.put("exp", expires);
        final OAuth2AccessToken token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, value, issued,
                expires, old.getToken().getScopes());
        this.authorizations.save(OAuth2Authorization.from(authorization).token(token, metadata -> metadata.put(
                OAuth2Authorization.Token.CLAIMS_METADATA_NAME, claims)).build());
        return value;
    }

    /**
     * Returns the challenge the agents' endpoint answers a token with.
     *
     * @param token the token
     * @return the {@code WWW-Authenticate} header, or the empty string
     */
    @NotNull
    private String challenge(@NotNull final String token) {
        return new HttpTestClient(this.port).fetch("POST", "/mcp", "{}", Map.of("Authorization", "Bearer " + token))
                .headers().firstValue("WWW-Authenticate").orElse("");
    }
}
