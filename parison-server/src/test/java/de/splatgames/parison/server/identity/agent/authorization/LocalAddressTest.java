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
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.ProxiedRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks that one server reached over a local address while a public address is set is the same resource under both:
 * discovery names the address the client asked through, a token bound to either address works on the other, and a
 * token or request for any other origin is refused.
 *
 * <p>A request through the public address is sent as a reverse proxy on the same machine forwards it: over
 * {@code localhost}, with the public name in {@code Host} ({@link ProxiedRequest}).
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(AgentSignIn.Beans.class)
final class LocalAddressTest {

    /**
     * The public address the tests set.
     */
    @NotNull
    private static final String PUBLIC = "https://parison.example.com";

    /**
     * The host of {@link #PUBLIC}, as the proxy forwards it.
     */
    @NotNull
    private static final String PUBLIC_HOST = "parison.example.com";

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
     * Knows the public address.
     */
    @Autowired
    private ServerSettings settings;

    /**
     * The rig that signs agents in.
     */
    private AgentSignIn rig;

    /**
     * The administrator's browser, which also changes the public address.
     */
    private HttpTestClient admin;

    /**
     * Switches agents on, creates the rig and signs the administrator in.
     */
    @BeforeEach
    void agentsOn() {
        AgentSignIn.agents(this.jdbc, true, true);
        this.rig = new AgentSignIn(this.port);
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
    }

    /**
     * Clears the public address again.
     */
    @AfterEach
    void clearPublicAddress() {
        this.publicAddress("");
    }

    @Test
    @DisplayName("over localhost, the metadata, the challenge and the issuer name the local address the client asked "
            + "through, though a public address is set")
    void discoveryNamesTheLocalAddress() {
        this.publicAddress(PUBLIC);

        final JsonNode resource = this.local("/.well-known/oauth-protected-resource/mcp");
        assertThat(resource.get("resource").stringValue()).isEqualTo(this.rig.resource());
        assertThat(resource.get("authorization_servers").valueStream().map(JsonNode::stringValue).toList())
                .containsExactly(this.rig.origin());
        final JsonNode server = this.local("/.well-known/oauth-authorization-server");
        assertThat(server.get("issuer").stringValue()).isEqualTo(this.rig.origin());
        assertThat(server.get("authorization_endpoint").stringValue())
                .isEqualTo(this.rig.origin() + "/oauth2/authorize");
        assertThat(new HttpTestClient(this.port).fetch("POST", "/mcp", "{}", Map.of()).headers()
                .firstValue("WWW-Authenticate")).hasValue("Bearer resource_metadata=\""
                + this.rig.origin() + "/.well-known/oauth-protected-resource/mcp\"");

        final ProxiedRequest proxied = ProxiedRequest.send(this.port, "GET",
                "/.well-known/oauth-protected-resource/mcp", PUBLIC_HOST, Map.of());
        assertThat(proxied.status()).isEqualTo(200);
        assertThat(proxied.tree().get("resource").stringValue()).isEqualTo(PUBLIC + "/mcp");
    }

    @Test
    @DisplayName("a token bound to the public /mcp is accepted on localhost and through the public address")
    void publicTokenWorksLocally() {
        this.publicAddress(PUBLIC);

        final String token = this.token(PUBLIC + "/mcp");

        assertThat(this.rig.mcp(token).status()).isEqualTo(200);
        assertThat(this.proxiedMcp(token, PUBLIC_HOST)).isEqualTo(200);
    }

    @Test
    @DisplayName("a token issued over localhost before the public address was set works through it afterwards")
    void localTokenWorksPublicly() {
        final String token = this.rig.connect(this.admin).access();

        this.publicAddress(PUBLIC);

        assertThat(this.rig.mcp(token).status()).isEqualTo(200);
        assertThat(this.proxiedMcp(token, PUBLIC_HOST)).isEqualTo(200);
    }

    @Test
    @DisplayName("a token bound to an origin that is no longer the server's own is refused locally and publicly")
    void foreignAudienceRefused() {
        this.publicAddress(PUBLIC);
        final String token = this.token(PUBLIC + "/mcp");
        assertThat(this.rig.mcp(token).status()).isEqualTo(200);

        this.publicAddress("https://other.example.org");

        assertThat(this.rig.mcp(token).status()).isEqualTo(401);
        assertThat(this.proxiedMcp(token, "other.example.org")).isEqualTo(401);
        assertThat(this.proxiedMcp(token, PUBLIC_HOST)).isEqualTo(401);
    }

    @Test
    @DisplayName("a client asking for a foreign resource, or a local address on another port, gets invalid_target")
    void foreignResourceRefused() {
        this.publicAddress(PUBLIC);
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);

        final HttpResponse<byte[]> asked = AgentSignIn.get(this.admin, this.rig.authorizePath(clientId,
                AgentSignIn.CLAUDE_CALLBACK, AgentSignIn.verifier(), Map.of("resource", "https://evil.example/mcp")));
        assertThat(AgentSignIn.query(AgentSignIn.location(asked))).containsEntry("error", "invalid_target");

        for (final String foreign : List.of("https://evil.example/mcp", "http://localhost:1/mcp",
                PUBLIC + "/other")) {
            final String verifier = AgentSignIn.verifier();
            final Map<String, String> extra = new HashMap<>();
            extra.put("resource", null);
            final String back = this.rig.authorize(this.admin, clientId, AgentSignIn.CLAUDE_CALLBACK, verifier,
                    extra);
            final HttpResponse<byte[]> refused = this.rig.token(clientId, AgentSignIn.query(back).get("code"),
                    AgentSignIn.CLAUDE_CALLBACK, verifier, foreign);
            assertThat(refused.statusCode()).as(foreign).isEqualTo(400);
            assertThat(new String(refused.body(), StandardCharsets.UTF_8)).as(foreign).contains("invalid_target");
        }
    }

    @Test
    @DisplayName("the server's own origins are the public address, the origin served and local addresses on its port")
    void ownOrigins() {
        this.publicAddress(PUBLIC);
        final MockHttpServletRequest loopback = request("localhost", "127.0.0.1");

        assertThat(PublicOrigin.local(loopback)).isTrue();
        assertThat(PublicOrigin.served(this.settings, loopback)).isEqualTo("http://localhost:8080");
        assertThat(PublicOrigin.origin(this.settings, loopback)).isEqualTo(PUBLIC);
        for (final String own : List.of("http://localhost:8080", "http://127.0.0.1:8080", "http://[::1]:8080",
                "https://localhost:8080", "http://app.localhost:8080", PUBLIC, PUBLIC + "/",
                "HTTPS://Parison.Example.com")) {
            assertThat(PublicOrigin.own(this.settings, loopback, own)).as(own).isTrue();
        }
        for (final String foreign : List.of("http://localhost:9999", "http://localhost", "https://evil.example",
                "http://localhost.evil.example:8080", "http://localhost:8080/path", "ftp://localhost:8080",
                "http://user@localhost:8080", "http://192.168.1.20:8080", "not an origin", " ")) {
            assertThat(PublicOrigin.own(this.settings, loopback, foreign)).as(foreign).isFalse();
        }
        assertThat(PublicOrigin.own(this.settings, loopback, null)).isFalse();

        final MockHttpServletRequest network = request("192.168.1.20", "192.168.1.20");
        assertThat(PublicOrigin.local(network)).isTrue();
        assertThat(PublicOrigin.served(this.settings, network)).isEqualTo("http://192.168.1.20:8080");
        assertThat(PublicOrigin.own(this.settings, network, "http://192.168.1.20:8080")).isTrue();
        assertThat(PublicOrigin.own(this.settings, network, "http://192.168.1.21:8080")).isFalse();

        final MockHttpServletRequest rebound = request("evil.example", "127.0.0.1");
        assertThat(PublicOrigin.local(rebound)).isFalse();
        assertThat(PublicOrigin.served(this.settings, rebound)).isEqualTo(PUBLIC);
        assertThat(PublicOrigin.own(this.settings, rebound, "http://evil.example:8080")).isFalse();
        assertThat(PublicOrigin.own(this.settings, rebound, "http://localhost:8080")).isTrue();
    }

    /**
     * Sets or clears the public address through the administration, confirming the password first.
     *
     * @param address the address, or empty to clear it
     */
    private void publicAddress(@NotNull final String address) {
        this.admin.send("POST", "/api/v1/session/confirm", HttpTestClient.json(Map.of("password",
                HttpTestClient.PASSWORD)));
        assertThat(this.admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("publicUrl",
                address))).status()).isEqualTo(200);
    }

    /**
     * Reads a JSON document anonymously over localhost.
     *
     * @param path the path
     * @return the document
     */
    @NotNull
    private JsonNode local(@NotNull final String path) {
        final HttpTestClient.Answer answer = new HttpTestClient(this.port).send("GET", path, null);
        assertThat(answer.status()).as(path).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Connects a client over localhost, asking for a token bound to a resource.
     *
     * @param resource the resource the client names in both requests
     * @return the access token
     */
    @NotNull
    private String token(@NotNull final String resource) {
        final String clientId = this.rig.registered("Claude", AgentSignIn.CLAUDE_CALLBACK);
        final String verifier = AgentSignIn.verifier();
        final String back = this.rig.authorize(this.admin, clientId, AgentSignIn.CLAUDE_CALLBACK, verifier,
                Map.of("resource", resource));
        final HttpResponse<byte[]> tokens = this.rig.token(clientId, AgentSignIn.query(back).get("code"),
                AgentSignIn.CLAUDE_CALLBACK, verifier, resource);
        assertThat(tokens.statusCode()).isEqualTo(200);
        return AgentSignIn.json(tokens).get("access_token").stringValue();
    }

    /**
     * Calls the agents' endpoint through a proxy that forwards a host name.
     *
     * @param token the bearer token
     * @param host  the host the proxy forwards
     * @return the status
     */
    private int proxiedMcp(@NotNull final String token, @NotNull final String host) {
        return ProxiedRequest.send(this.port, "POST", "/mcp", host, Map.of("Authorization", "Bearer " + token,
                "Content-Type", "application/json"), "{}").status();
    }

    /**
     * Makes a request that arrived on port 8080 of an interface.
     *
     * @param host      the host the request names
     * @param localAddr the address of the interface it arrived on
     * @return the request
     */
    @NotNull
    private static MockHttpServletRequest request(@NotNull final String host, @NotNull final String localAddr) {
        final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setScheme("http");
        request.setServerName(host);
        request.setServerPort(8080);
        request.setLocalPort(8080);
        request.setLocalAddr(localAddr);
        return request;
    }
}
