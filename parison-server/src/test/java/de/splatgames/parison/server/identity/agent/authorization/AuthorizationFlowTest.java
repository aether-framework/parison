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
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Walks an agent's sign-in the way a client and a person's browser do, and takes every wrong turn a client or an
 * attacker can take on the way: registration with addresses off the allowlist, an authorization request without PKCE
 * or for another resource, a sign-in the person never consented to, a consent without a fresh proof or by someone
 * else, a code exchanged without its verifier or twice, a refresh token used after it was rotated.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({AgentSignIn.Beans.class, AuthorizationFlowTest.Clocks.class})
final class AuthorizationFlowTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Writes settings directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The connections, in memory.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

    /**
     * The clock of the server's own checks, such as how fresh a proof is.
     */
    @Autowired
    private SettableClock clock;

    /**
     * The rig that signs agents in.
     */
    private AgentSignIn rig;

    /**
     * Switches agents and self-registration on, with the default allowlist, and creates the rig.
     */
    @BeforeEach
    void agentsOn() {
        AgentSignIn.agents(this.jdbc, true, true);
        this.jdbc.sql("DELETE FROM server_setting WHERE name = 'agents.redirect-allowlist'").update();
        this.rig = new AgentSignIn(this.port);
    }

    @Test
    @DisplayName("a client registers itself with allowlisted addresses, Cursor's web and desktop callbacks included")
    void registersAllowedClients() {
        final HttpTestClient.Answer claude = this.rig.register("Claude", AgentSignIn.CLAUDE_CALLBACK);
        assertThat(claude.status()).isEqualTo(201);
        assertThat(claude.tree().get("client_id").stringValue()).isNotBlank();
        assertThat(claude.tree().get("token_endpoint_auth_method").stringValue()).isEqualTo("none");

        assertThat(this.rig.register("Cursor", AgentSignIn.CURSOR_CALLBACK, AgentSignIn.CURSOR_DESKTOP_CALLBACK)
                .status()).isEqualTo(201);
        assertThat(this.rig.register("Claude Code", "http://127.0.0.1:53111/callback").status()).isEqualTo(201);
        assertThat(this.rig.register("VS Code", "http://localhost:33418/").status()).isEqualTo(201);
    }

    @Test
    @DisplayName("a registration with any address off the allowlist is refused whole")
    void refusesAddressesOffTheAllowlist() {
        for (final List<String> redirects : List.<List<String>>of(
                List.of("https://evil.example.com/callback"),
                List.of(AgentSignIn.CLAUDE_CALLBACK, "https://evil.example.com/callback"),
                List.of("https://claude.ai.evil.example.com/api/mcp/auth_callback"),
                List.of("https://claude.ai@evil.example.com/api/mcp/auth_callback"),
                List.of("https://claude.ai/api/mcp/auth_callback/../../steal"),
                List.of("https://claude.ai/api/mcp/auth_callback#fragment"),
                List.of("http://claude.ai/api/mcp/auth_callback"),
                List.of("https://CLAUDE.ai/api/mcp/auth_callback2"),
                List.of("http://localhost.evil.example.com:8787/callback"),
                List.of("http://192.168.1.20:8787/callback"),
                List.of("javascript:alert(1)"),
                List.of())) {
            final HttpTestClient.Answer answer = this.rig.register("Mallory", redirects.toArray(String[]::new));
            assertThat(answer.status()).as(redirects.toString()).isEqualTo(400);
            assertThat(answer.tree().get("error").stringValue()).as(redirects.toString())
                    .isIn("invalid_redirect_uri", "invalid_client_metadata", "invalid_request");
        }
    }

    @Test
    @DisplayName("a client may register only the code flow with refresh, as a public client or with a secret")
    void refusesOtherGrants() {
        final Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("client_name", "Robot");
        metadata.put("redirect_uris", List.of(AgentSignIn.CLAUDE_CALLBACK));
        metadata.put("grant_types", List.of("client_credentials"));
        assertThat(this.rig.register(metadata).status()).isEqualTo(400);

        metadata.put("grant_types", List.of("authorization_code", "urn:ietf:params:oauth:grant-type:device_code"));
        assertThat(this.rig.register(metadata).status()).isEqualTo(400);

        metadata.put("grant_types", List.of("authorization_code", "refresh_token"));
        metadata.put("scope", "parison:read openid admin");
        assertThat(this.rig.register(metadata).status()).isEqualTo(400);

        metadata.put("scope", "parison:read parison:write");
        metadata.put("token_endpoint_auth_method", "client_secret_basic");
        final HttpTestClient.Answer confidential = this.rig.register(metadata);
        assertThat(confidential.status()).isEqualTo(201);
        assertThat(confidential.tree().get("client_secret").stringValue()).isNotBlank();
    }

    @Test
    @DisplayName("registration is refused while agents or self-registration are switched off")
    void registrationSwitchedOff() {
        AgentSignIn.agents(this.jdbc, true, false);
        assertThat(this.rig.register("Claude", AgentSignIn.CLAUDE_CALLBACK).status()).isIn(400, 401, 403);

        AgentSignIn.agents(this.jdbc, false, true);
        assertThat(this.rig.register("Claude", AgentSignIn.CLAUDE_CALLBACK).status()).isIn(400, 401, 403);

        AgentSignIn.agents(this.jdbc, true, true);
        assertThat(this.rig.register("Claude", AgentSignIn.CLAUDE_CALLBACK).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("an administrator's allowlist entry ending in /* admits its paths, and shrinking it stops sign-ins")
    void administratorAllowlist() {
        AgentSignIn.setting(this.jdbc, "agents.redirect-allowlist", "https://agents.example.com/oauth/*\n"
                + AgentSignIn.CLAUDE_CALLBACK);
        assertThat(this.rig.register("Own", "https://agents.example.com/oauth/back").status()).isEqualTo(201);
        assertThat(this.rig.register("Own", "https://agents.example.com/other").status()).isEqualTo(400);
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        assertThat(this.rig.register("Cursor", AgentSignIn.CURSOR_CALLBACK).status()).isEqualTo(400);

        AgentSignIn.setting(this.jdbc, "agents.redirect-allowlist", "https://agents.example.com/oauth/*");
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpResponse<byte[]> refused = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of()));

        assertThat(refused.statusCode()).isEqualTo(400);
        assertThat(AgentSignIn.location(refused)).isEmpty();
    }

    @Test
    @DisplayName("a person who is not signed in is sent to the login with the authorization request as next")
    void loginFirst() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final String path = this.rig.authorizePath(clientId, AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(),
                Map.of());

        final HttpResponse<byte[]> answer = AgentSignIn.get(new HttpTestClient(this.port), path);

        assertThat(answer.statusCode()).isEqualTo(302);
        final String location = AgentSignIn.location(answer);
        assertThat(location).startsWith("/login?next=");
        assertThat(URLDecoder.decode(location.substring("/login?next=".length()), StandardCharsets.UTF_8))
                .isEqualTo(path);
    }

    @Test
    @DisplayName("a signed-in person always reaches the consent page, which names the client and where the code goes")
    void consentPage() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final int before = this.adminConnections();

        for (int round = 0; round < 2; round++) {
            final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                    AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of()));
            assertThat(asked.statusCode()).isEqualTo(302);
            final String page = AgentSignIn.location(asked);
            assertThat(page).startsWith(this.rig.origin() + "/connect?").doesNotContain("code=");
            final String state = AgentSignIn.query(page).get("state");

            final HttpTestClient.Answer described = AgentSignIn.describe(browser, state);
            assertThat(described.status()).isEqualTo(200);
            final JsonNode view = described.tree();
            assertThat(view.get("client").get("id").stringValue()).isEqualTo(clientId);
            assertThat(view.get("client").get("name").stringValue()).isEqualTo("Claude");
            assertThat(view.get("client").get("redirectUri").stringValue()).isEqualTo(AgentSignIn.CLAUDE_CALLBACK);
            assertThat(view.get("client").get("redirectHost").stringValue()).isEqualTo("claude.ai");
            assertThat(view.get("client").get("loopback").booleanValue()).isFalse();
            assertThat(view.get("scopes").valueStream().map(JsonNode::stringValue).toList())
                    .containsExactlyInAnyOrder("parison:read", "parison:write");
            this.rig.authorize(browser, clientId, AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier());
        }
        assertThat(this.adminConnections()).as("the second consent of the same client updates its connection")
                .isEqualTo(before + 1);
    }

    @Test
    @DisplayName("the consent page warns about a client that returns only to this machine")
    void loopbackWarning() {
        final String clientId = this.rig.registered("Claude Code", "http://127.0.0.1:53111/callback");
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                "http://127.0.0.1:60000/callback", AgentSignIn.verifier(), Map.of()));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");

        final JsonNode view = AgentSignIn.describe(browser, state).tree();

        assertThat(view.get("client").get("loopback").booleanValue()).isTrue();
        assertThat(view.get("client").get("redirectHost").stringValue()).isEqualTo("127.0.0.1");
        assertThat(view.get("client").get("redirectUri").stringValue()).isEqualTo("http://127.0.0.1:60000/callback");
    }

    @Test
    @DisplayName("a full sign-in returns the code with the client's state and the issuer, and the code works once")
    void fullSignIn() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final String verifier = AgentSignIn.verifier();
        final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, verifier, Map.of("state", "s-42")));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final HttpTestClient.Answer consented = browser.send("POST", "/api/v1/agents/consent",
                HttpTestClient.json(Map.of("state", state, "name", "Lektor-Bot", "ownParticipant", true,
                        "mode", "SUGGEST_DELICATE", "grant", Map.of("projects", List.of()))));
        assertThat(consented.status()).isEqualTo(200);
        assertThat(consented.tree().get("action").stringValue()).isEqualTo("/oauth2/authorize");

        final HttpResponse<byte[]> decided = AgentSignIn.post(browser, "/oauth2/authorize",
                AgentSignIn.fields(consented.tree()));

        assertThat(decided.statusCode()).isEqualTo(302);
        final Map<String, String> back = AgentSignIn.query(AgentSignIn.location(decided));
        assertThat(AgentSignIn.location(decided)).startsWith(AgentSignIn.CLAUDE_CALLBACK + "?");
        assertThat(back).containsEntry("state", "s-42").containsEntry("iss", this.rig.origin()).containsKey("code");
        final AgentConnection connection = this.connections.of(this.users.findByUsername("admin").orElseThrow().id())
                .getFirst();
        assertThat(connection.name()).isEqualTo("Lektor-Bot");
        assertThat(connection.ownParticipant()).isTrue();
        assertThat(connection.mode()).isEqualTo(AgentMode.SUGGEST_DELICATE);
        assertThat(connection.clientId()).isEqualTo(clientId);
        assertThat(connection.clientName()).isEqualTo("Claude");
        assertThat(connection.redirectHost()).isEqualTo("claude.ai");

        final HttpResponse<byte[]> tokens = this.rig.token(clientId, back.get("code"), AgentSignIn.CLAUDE_CALLBACK,
                verifier, this.rig.resource());
        assertThat(tokens.statusCode()).isEqualTo(200);
        final JsonNode body = AgentSignIn.json(tokens);
        assertThat(body.get("token_type").stringValue()).isEqualTo("Bearer");
        assertThat(this.rig.mcp(body.get("access_token").stringValue()).tree().get("connection").stringValue())
                .isEqualTo(connection.id().toString());

        final HttpResponse<byte[]> again = this.rig.token(clientId, back.get("code"), AgentSignIn.CLAUDE_CALLBACK,
                verifier, this.rig.resource());
        assertThat(again.statusCode()).isEqualTo(400);
        assertThat(AgentSignIn.json(again).get("error").stringValue()).isEqualTo("invalid_grant");
    }

    @Test
    @DisplayName("the consent page's hand-back answers with the address back to the client as JSON, never cached, "
            + "and the code in it works once")
    void handBackAsJson() {
        final String clientId = this.rig.registered("Claude Code", "http://127.0.0.1:53111/callback");
        final String redirect = "http://127.0.0.1:60001/callback";
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final String verifier = AgentSignIn.verifier();
        final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId, redirect,
                verifier, Map.of("state", "s-9")));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final HttpTestClient.Answer consented = AgentSignIn.consent(browser, state);
        assertThat(consented.status()).isEqualTo(200);

        final HttpResponse<byte[]> decided = AgentSignIn.handBack(browser, consented.tree().get("action")
                .stringValue(), AgentSignIn.fields(consented.tree()));

        assertThat(decided.statusCode()).isEqualTo(200);
        assertThat(decided.headers().firstValue("Location")).isEmpty();
        assertThat(decided.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(decided.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
        final String location = AgentSignIn.json(decided).get("location").stringValue();
        assertThat(location).startsWith(redirect + "?");
        final Map<String, String> back = AgentSignIn.query(location);
        assertThat(back).containsEntry("state", "s-9").containsEntry("iss", this.rig.origin()).containsKey("code");
        assertThat(AgentSignIn.describe(browser, state).status()).isEqualTo(404);
        assertThat(AgentSignIn.handBack(browser, consented.tree().get("action").stringValue(),
                AgentSignIn.fields(consented.tree())).statusCode()).isNotEqualTo(200);

        assertThat(this.rig.token(clientId, back.get("code"), redirect, verifier, this.rig.resource()).statusCode())
                .isEqualTo(200);
        assertThat(this.rig.token(clientId, back.get("code"), redirect, verifier, this.rig.resource()).statusCode())
                .isEqualTo(400);
    }

    @Test
    @DisplayName("refusing through the consent page's hand-back answers with the error address as JSON")
    void handBackDenied() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of("state", "s-3")));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final JsonNode deny = AgentSignIn.describe(browser, state).tree().get("deny");

        final HttpResponse<byte[]> denied = AgentSignIn.handBack(browser, deny.get("action").stringValue(),
                AgentSignIn.fields(deny));

        assertThat(denied.statusCode()).isEqualTo(200);
        final String location = AgentSignIn.json(denied).get("location").stringValue();
        assertThat(location).startsWith(AgentSignIn.CLAUDE_CALLBACK + "?");
        assertThat(AgentSignIn.query(location)).containsEntry("error", "access_denied").containsEntry("state", "s-3")
                .containsEntry("iss", this.rig.origin()).doesNotContainKey("code");
    }

    @Test
    @DisplayName("the consent page keeps form-action 'self': it navigates to the client, it posts no form there")
    void consentPagePostsOnlyToItself() {
        final HttpResponse<byte[]> page = AgentSignIn.get(new HttpTestClient(this.port).loginAsAdministrator(),
                "/connect?state=x");

        assertThat(page.headers().firstValue("Content-Security-Policy").orElse(""))
                .endsWith("form-action 'self'");
    }

    @Test
    @DisplayName("an authorization request without PKCE S256 goes back to the client with an error and the issuer")
    void pkceRequired() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final Map<String, String> missing = new HashMap<>();
        missing.put("code_challenge", null);
        missing.put("code_challenge_method", null);

        for (final Map<String, String> extra : List.of(missing, Map.of("code_challenge_method", "plain"))) {
            final HttpResponse<byte[]> answer = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                    AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), extra));
            assertThat(answer.statusCode()).isEqualTo(302);
            final Map<String, String> back = AgentSignIn.query(AgentSignIn.location(answer));
            assertThat(back).containsEntry("error", "invalid_request").containsEntry("iss", this.rig.origin())
                    .doesNotContainKey("code");
        }
    }

    @Test
    @DisplayName("a code is exchanged only with its own verifier")
    void verifierRequired() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();

        for (final String sent : new String[] {null, AgentSignIn.verifier()}) {
            final String verifier = AgentSignIn.verifier();
            final String code = AgentSignIn.query(this.rig.authorize(browser, clientId, AgentSignIn.CLAUDE_CALLBACK,
                    verifier)).get("code");
            final HttpResponse<byte[]> answer = this.rig.token(clientId, code, AgentSignIn.CLAUDE_CALLBACK, sent,
                    this.rig.resource());
            assertThat(answer.statusCode()).isIn(400, 401);
            assertThat(new String(answer.body(), StandardCharsets.UTF_8)).doesNotContain("access_token");
        }
    }

    @Test
    @DisplayName("a request for another resource is refused at the authorization and at the token endpoint")
    void resourceIndicators() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();

        for (final String other : List.of("https://other.example.com/mcp", this.rig.origin(),
                this.rig.origin() + "/api", this.rig.resource() + "/x")) {
            final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                    AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of("resource", other)));
            assertThat(asked.statusCode()).as(other).isEqualTo(302);
            assertThat(AgentSignIn.query(AgentSignIn.location(asked))).as(other)
                    .containsEntry("error", "invalid_target").containsEntry("iss", this.rig.origin());
        }

        final String verifier = AgentSignIn.verifier();
        final String code = AgentSignIn.query(this.rig.authorize(browser, clientId, AgentSignIn.CLAUDE_CALLBACK,
                verifier)).get("code");
        final HttpResponse<byte[]> refused = this.rig.token(clientId, code, AgentSignIn.CLAUDE_CALLBACK, verifier,
                "https://other.example.com/mcp");
        assertThat(refused.statusCode()).isEqualTo(400);
        assertThat(AgentSignIn.json(refused).get("error").stringValue()).isEqualTo("invalid_target");
    }

    @Test
    @DisplayName("a token asked for without a resource is still bound to the agents' endpoint")
    void resourceDefaultsToTheEndpoint() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final String verifier = AgentSignIn.verifier();
        final Map<String, String> without = new HashMap<>();
        without.put("resource", null);
        final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, verifier, without));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final HttpTestClient.Answer consented = AgentSignIn.consent(browser, state);
        final String code = AgentSignIn.query(AgentSignIn.location(AgentSignIn.post(browser, "/oauth2/authorize",
                AgentSignIn.fields(consented.tree())))).get("code");

        final HttpResponse<byte[]> tokens = this.rig.token(clientId, code, AgentSignIn.CLAUDE_CALLBACK, verifier,
                null);

        assertThat(tokens.statusCode()).isEqualTo(200);
        assertThat(this.rig.mcp(AgentSignIn.json(tokens).get("access_token").stringValue()).status())
                .isEqualTo(200);
    }

    @Test
    @DisplayName("posting the consent form without consenting through the API denies the sign-in")
    void formWithoutConsentDenies() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of("state", "s-7")));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final int before = this.adminConnections();

        final HttpResponse<byte[]> forged = AgentSignIn.post(browser, "/oauth2/authorize", List.of(
                Map.entry("client_id", clientId), Map.entry("state", state), Map.entry("scope", "parison:read"),
                Map.entry("scope", "parison:write")));

        assertThat(forged.statusCode()).isEqualTo(302);
        assertThat(AgentSignIn.query(AgentSignIn.location(forged))).containsEntry("error", "access_denied")
                .containsEntry("state", "s-7").containsEntry("iss", this.rig.origin()).doesNotContainKey("code");
        assertThat(this.adminConnections()).isEqualTo(before);
    }

    @Test
    @DisplayName("the deny form the consent page offers sends the client away with access_denied")
    void denying() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of()));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final JsonNode deny = AgentSignIn.describe(browser, state).tree().get("deny");

        final HttpResponse<byte[]> denied = AgentSignIn.post(browser, deny.get("action").stringValue(),
                AgentSignIn.fields(deny));

        assertThat(AgentSignIn.query(AgentSignIn.location(denied))).containsEntry("error", "access_denied");
        assertThat(AgentSignIn.describe(browser, state).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("only the person who was asked can see or answer the consent, and only once")
    void consentBelongsToItsPerson() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient mallory = admin.createUser(this.port, "mallory");
        final HttpResponse<byte[]> asked = AgentSignIn.get(admin, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of()));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final int before = this.adminConnections();

        assertThat(AgentSignIn.describe(mallory, state).status()).isEqualTo(404);
        assertThat(AgentSignIn.consent(mallory, state).status()).isEqualTo(404);
        assertThat(AgentSignIn.describe(new HttpTestClient(this.port), state).status()).isEqualTo(401);
        assertThat(AgentSignIn.describe(admin, "made-up").status()).isEqualTo(404);

        assertThat(AgentSignIn.consent(admin, state).status()).isEqualTo(200);
        assertThat(AgentSignIn.consent(admin, state).status()).isEqualTo(409);
        assertThat(this.adminConnections()).isEqualTo(before + 1);
        assertThat(this.connections.of(this.users.findByUsername("mallory").orElseThrow().id())).isEmpty();
    }

    @Test
    @DisplayName("consenting needs a fresh proof from a browser, never an API token")
    void consentNeedsAFreshProof() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpResponse<byte[]> asked = AgentSignIn.get(admin, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of()));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final String token = admin.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().get("text").stringValue();

        assertThat(AgentSignIn.consent(HttpTestClient.withToken(this.port, token), state).status()).isEqualTo(403);

        this.clock.advance(Duration.ofMinutes(11));
        final HttpTestClient.Answer stale = AgentSignIn.consent(admin, state);
        assertThat(stale.status()).isEqualTo(403);
        assertThat(stale.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:confirm-identity");
        assertThat(admin.send("POST", "/api/v1/session/confirm", HttpTestClient.json(Map.of("password",
                HttpTestClient.PASSWORD))).status()).isIn(200, 204);

        assertThat(AgentSignIn.consent(admin, state).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("consent is refused with a reason for a bad name, mode or grant")
    void consentValidated() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpResponse<byte[]> asked = AgentSignIn.get(admin, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of()));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");

        for (final Map<String, Object> body : List.<Map<String, Object>>of(
                Map.of("state", state, "name", " ", "ownParticipant", false, "mode", "ACCEPT_ALL",
                        "grant", Map.of("projects", List.of())),
                Map.of("state", state, "name", "x".repeat(129), "ownParticipant", false, "mode", "ACCEPT_ALL",
                        "grant", Map.of("projects", List.of())),
                Map.of("state", state, "name", "Claude", "ownParticipant", false, "mode", "ANYTHING",
                        "grant", Map.of("projects", List.of())),
                Map.of("state", state, "name", "Claude", "ownParticipant", false, "mode", "ACCEPT_ALL",
                        "grant", Map.of("projects", "everything")))) {
            assertThat(admin.send("POST", "/api/v1/agents/consent", HttpTestClient.json(body)).status())
                    .as(body.toString()).isIn(400, 422);
        }
        assertThat(AgentSignIn.consent(admin, state).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("while agents are switched off no sign-in starts, and a pending consent cannot be given")
    void agentsOff() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpResponse<byte[]> asked = AgentSignIn.get(admin, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of()));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final int before = this.adminConnections();

        AgentSignIn.agents(this.jdbc, false, true);

        final HttpResponse<byte[]> refused = AgentSignIn.get(admin, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of()));
        assertThat(AgentSignIn.query(AgentSignIn.location(refused))).containsEntry("error", "access_denied")
                .doesNotContainKey("code");
        assertThat(AgentSignIn.consent(admin, state).status()).isEqualTo(403);
        assertThat(this.adminConnections()).isEqualTo(before);
    }

    @Test
    @DisplayName("refreshing rotates the refresh token and replaces the access token; the old ones stop working")
    void refreshRotates() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);

        final HttpResponse<byte[]> refreshed = this.rig.refresh(tokens.clientId(), tokens.refresh(),
                this.rig.resource());

        assertThat(refreshed.statusCode()).isEqualTo(200);
        final JsonNode body = AgentSignIn.json(refreshed);
        final String access = body.get("access_token").stringValue();
        final String refresh = body.get("refresh_token").stringValue();
        assertThat(access).startsWith("mcp_at_").isNotEqualTo(tokens.access());
        assertThat(refresh).startsWith("mcp_rt_").isNotEqualTo(tokens.refresh());
        assertThat(this.rig.mcp(access).status()).isEqualTo(200);
        assertThat(this.rig.mcp(tokens.access()).status()).isEqualTo(401);

        final HttpResponse<byte[]> elsewhere = this.rig.refresh(tokens.clientId(), refresh,
                "https://other.example.com/mcp");
        assertThat(elsewhere.statusCode()).isEqualTo(400);
        assertThat(AgentSignIn.json(elsewhere).get("error").stringValue()).isEqualTo("invalid_target");

        // The replaced refresh token coming back ends the whole sign-in, the newest tokens included.
        assertThat(this.rig.refresh(tokens.clientId(), tokens.refresh(), null).statusCode()).isEqualTo(400);
        assertThat(this.rig.refresh(tokens.clientId(), refresh, null).statusCode()).isEqualTo(400);
        assertThat(this.rig.mcp(access).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a redirect address the client did not register is refused without sending the browser anywhere")
    void unregisteredRedirect() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();

        final HttpResponse<byte[]> answer = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                "https://evil.example.com/callback", AgentSignIn.verifier(), Map.of()));

        assertThat(answer.statusCode()).isEqualTo(400);
        assertThat(AgentSignIn.location(answer)).isEmpty();
    }

    @Test
    @DisplayName("consenting again for the same client updates its connection instead of adding a second one, "
            + "and the earlier sign-in's token reaches the updated connection")
    void secondConsentUpdates() {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final String first = this.signedIn(browser, clientId, "First-Bot", "SUGGEST_PER_AREA");
        final int before = this.adminConnections();
        final String second = this.signedIn(browser, clientId, "Second-Bot", "SUGGEST_DELICATE");

        assertThat(this.adminConnections()).as("no second connection").isEqualTo(before);
        final List<AgentConnection> ofClient = this.connections.of(this.users.findByUsername("admin").orElseThrow()
                .id()).stream().filter(connection -> connection.clientId().equals(clientId)).toList();
        assertThat(ofClient).hasSize(1);
        assertThat(ofClient.getFirst().name()).isEqualTo("Second-Bot");
        assertThat(ofClient.getFirst().mode()).isEqualTo(AgentMode.SUGGEST_DELICATE);
        assertThat(this.rig.mcp(first).tree().get("connection").stringValue())
                .isEqualTo(ofClient.getFirst().id().toString());
        assertThat(this.rig.mcp(second).tree().get("connection").stringValue())
                .isEqualTo(ofClient.getFirst().id().toString());

        final String other = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        this.signedIn(browser, other, "Other-Bot", "SUGGEST_PER_AREA");
        assertThat(this.adminConnections()).as("another registered client is another connection")
                .isEqualTo(before + 1);
    }

    /**
     * Signs a client in through the consent page and returns the access token it gets.
     *
     * @param browser  the person's browser, signed in
     * @param clientId the client
     * @param name     the agent's name
     * @param mode     how freely it stores its changes
     * @return the access token
     */
    @NotNull
    private String signedIn(@NotNull final HttpTestClient browser, @NotNull final String clientId,
                            @NotNull final String name, @NotNull final String mode) {
        final String verifier = AgentSignIn.verifier();
        final HttpResponse<byte[]> asked = AgentSignIn.get(browser, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, verifier, Map.of("state", "s-" + name)));
        final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
        final HttpTestClient.Answer consented = browser.send("POST", "/api/v1/agents/consent",
                HttpTestClient.json(Map.of("state", state, "name", name, "ownParticipant", false,
                        "mode", mode, "grant", Map.of("projects", List.of()))));
        assertThat(consented.status()).isEqualTo(200);
        final HttpResponse<byte[]> decided = AgentSignIn.post(browser, "/oauth2/authorize",
                AgentSignIn.fields(consented.tree()));
        final Map<String, String> back = AgentSignIn.query(AgentSignIn.location(decided));
        final HttpResponse<byte[]> tokens = this.rig.token(clientId, back.get("code"), AgentSignIn.CLAUDE_CALLBACK,
                verifier, this.rig.resource());
        assertThat(tokens.statusCode()).isEqualTo(200);
        return AgentSignIn.json(tokens).get("access_token").stringValue();
    }

    /**
     * Counts the administrator's connections; the tests share one server, so each compares before and after.
     *
     * @return the number of connections
     */
    private int adminConnections() {
        return this.connections.of(this.users.findByUsername("admin").orElseThrow().id()).size();
    }

    /**
     * Gives the server a clock the test moves.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Clocks {

        /**
         * Creates the configuration.
         */
        Clocks() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
