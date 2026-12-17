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
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.ProxiedRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks what a client discovers before it signs in: the protected resource's metadata (RFC 9728), the authorization
 * server's metadata (RFC 8414) and the challenge of a refused call, on the server's own address and on the public
 * address an administrator set, as a request through a reverse proxy that forwards the public name sees it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(AgentSignIn.Beans.class)
final class AgentDiscoveryTest {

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
    @DisplayName("the protected resource names the agents' endpoint, this server as its issuer, the scopes and headers")
    void protectedResourceMetadata() {
        final JsonNode metadata = this.get("/.well-known/oauth-protected-resource/mcp");

        assertThat(metadata.get("resource").stringValue()).isEqualTo(this.rig.resource());
        assertThat(strings(metadata.get("authorization_servers"))).containsExactly(this.rig.origin());
        assertThat(strings(metadata.get("scopes_supported"))).containsExactly("parison:read", "parison:write");
        assertThat(strings(metadata.get("bearer_methods_supported"))).containsExactly("header");
        assertThat(metadata.has("tls_client_certificate_bound_access_tokens")
                && metadata.get("tls_client_certificate_bound_access_tokens").booleanValue()).isFalse();
    }

    @Test
    @DisplayName("the authorization server offers only the code flow with S256, the iss parameter and registration")
    void authorizationServerMetadata() {
        final JsonNode metadata = this.get("/.well-known/oauth-authorization-server");

        assertThat(metadata.get("issuer").stringValue()).isEqualTo(this.rig.origin());
        assertThat(metadata.get("authorization_endpoint").stringValue())
                .isEqualTo(this.rig.origin() + "/oauth2/authorize");
        assertThat(metadata.get("token_endpoint").stringValue()).isEqualTo(this.rig.origin() + "/oauth2/token");
        assertThat(metadata.get("registration_endpoint").stringValue())
                .isEqualTo(this.rig.origin() + "/oauth2/register");
        assertThat(strings(metadata.get("code_challenge_methods_supported"))).containsExactly("S256");
        assertThat(metadata.get("authorization_response_iss_parameter_supported").booleanValue()).isTrue();
        assertThat(strings(metadata.get("response_types_supported"))).containsExactly("code");
        assertThat(strings(metadata.get("grant_types_supported")))
                .containsExactlyInAnyOrder("authorization_code", "refresh_token");
        assertThat(strings(metadata.get("scopes_supported"))).containsExactly("parison:read", "parison:write");
        assertThat(strings(metadata.get("token_endpoint_auth_methods_supported"))).contains("none");
        assertThat(metadata.has("introspection_endpoint")).isFalse();
    }

    @Test
    @DisplayName("the registration endpoint is not offered while self-registration is off")
    void noRegistrationWhenOff() {
        AgentSignIn.agents(this.jdbc, true, false);

        assertThat(this.get("/.well-known/oauth-authorization-server").has("registration_endpoint")).isFalse();
    }

    @Test
    @DisplayName("a discovery document Parison does not serve, such as OpenID's, answers 404")
    void unknownDiscoveryDocuments() {
        for (final String path : List.of("/.well-known/openid-configuration", "/.well-known/openid-configuration/mcp",
                "/.well-known/oauth-authorization-server/unknown/deeper", "/.well-known/security")) {
            assertThat(new HttpTestClient(this.port).send("GET", path, null).status()).as(path).isEqualTo(404);
        }
    }

    @Test
    @DisplayName("token introspection is not open to clients, whatever their credentials")
    void noIntrospection() {
        final Map<String, Object> metadata = new HashMap<>();
        metadata.put("client_name", "Prober");
        metadata.put("redirect_uris", List.of(AgentSignIn.CLAUDE_CALLBACK));
        metadata.put("grant_types", List.of("authorization_code", "refresh_token"));
        metadata.put("token_endpoint_auth_method", "client_secret_post");
        final JsonNode client = this.rig.register(metadata).tree();
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens tokens = this.rig.connect(browser);

        final HttpResponse<byte[]> answer = AgentSignIn.post(new HttpTestClient(this.port), "/oauth2/introspect",
                List.of(Map.entry("token", tokens.access()), Map.entry("client_id",
                        client.get("client_id").stringValue()), Map.entry("client_secret",
                        client.get("client_secret").stringValue())));

        assertThat(answer.statusCode()).isIn(401, 403);
        assertThat(new String(answer.body(), StandardCharsets.UTF_8)).doesNotContain("active");
    }

    @Test
    @DisplayName("with a public address set, a request through the proxy sees it everywhere, and a token for it works "
            + "on the local address the client asked through")
    void publicAddress() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("publicUrl",
                "https://parison.example.com"))).status()).isEqualTo(200);
        try {
            final JsonNode resource = this.proxied("/.well-known/oauth-protected-resource/mcp");
            assertThat(resource.get("resource").stringValue()).isEqualTo("https://parison.example.com/mcp");
            assertThat(strings(resource.get("authorization_servers")))
                    .containsExactly("https://parison.example.com");
            final JsonNode server = this.proxied("/.well-known/oauth-authorization-server");
            assertThat(server.get("issuer").stringValue()).isEqualTo("https://parison.example.com");
            assertThat(server.get("token_endpoint").stringValue())
                    .isEqualTo("https://parison.example.com/oauth2/token");
            assertThat(ProxiedRequest.send(this.port, "POST", "/mcp", "parison.example.com", Map.of(
                    "Content-Type", "application/json"), "{}").header("WWW-Authenticate"))
                    .hasValue("Bearer resource_metadata=\""
                    + "https://parison.example.com/.well-known/oauth-protected-resource/mcp\"");

            final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
            final String verifier = AgentSignIn.verifier();
            final HttpResponse<byte[]> asked = AgentSignIn.get(admin, this.rig.authorizePath(clientId,
                    AgentSignIn.CLAUDE_CALLBACK, verifier, Map.of("resource", "https://parison.example.com/mcp")));
            assertThat(AgentSignIn.location(asked)).startsWith(this.rig.origin() + "/connect?");
            final String state = AgentSignIn.query(AgentSignIn.location(asked)).get("state");
            final HttpTestClient.Answer consented = AgentSignIn.consent(admin, state);
            final HttpResponse<byte[]> decided = AgentSignIn.post(admin, "/oauth2/authorize",
                    AgentSignIn.fields(consented.tree()));
            final Map<String, String> back = AgentSignIn.query(AgentSignIn.location(decided));
            assertThat(back).containsEntry("iss", this.rig.origin());
            final HttpResponse<byte[]> tokens = this.rig.token(clientId, back.get("code"),
                    AgentSignIn.CLAUDE_CALLBACK, verifier, "https://parison.example.com/mcp");
            assertThat(tokens.statusCode()).isEqualTo(200);
            assertThat(this.rig.mcp(AgentSignIn.json(tokens).get("access_token").stringValue()).status())
                    .isEqualTo(200);
        } finally {
            admin.send("POST", "/api/v1/session/confirm", HttpTestClient.json(Map.of("password",
                    HttpTestClient.PASSWORD)));
            assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("publicUrl", "")))
                    .status()).isEqualTo(200);
        }
    }

    /**
     * Reads a JSON document anonymously.
     *
     * @param path the path
     * @return the document
     */
    @NotNull
    private JsonNode get(@NotNull final String path) {
        final HttpTestClient.Answer answer = new HttpTestClient(this.port).send("GET", path, null);
        assertThat(answer.status()).as(path).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Reads a JSON document anonymously through a proxy that forwards the public address's name.
     *
     * @param path the path
     * @return the document
     */
    @NotNull
    private JsonNode proxied(@NotNull final String path) {
        final ProxiedRequest answer = ProxiedRequest.send(this.port, "GET", path, "parison.example.com", Map.of());
        assertThat(answer.status()).as(path).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Returns the texts of a JSON array.
     *
     * @param array the array
     * @return the texts in order
     */
    @NotNull
    private static List<String> strings(@NotNull final JsonNode array) {
        return array.valueStream().map(JsonNode::stringValue).toList();
    }
}
