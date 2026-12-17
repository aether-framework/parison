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

package de.splatgames.parison.server.platform.mcp.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionChange;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Protocol conformance of {@code /mcp} over real HTTP, for both generations, signed in the way a client signs in:
 * the modern generation's discovery, listing, calls, routing headers, versions and errors; the legacy generation's
 * handshake, listing and calls without sessions; the verbs and origins refused; credentials other than an agent's
 * never reaching a tool; and every call logged and recorded as the connection's use.
 *
 * <p>The server is the whole stack: sign-in, connections, permissions and the dispatcher. The one tool is a core tool
 * of the test that echoes its text and counts its runs, so a test sees whether a refused request reached it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(McpProtocolTest.Beans.class)
final class McpProtocolTest {

    /**
     * The modern revision.
     */
    @NotNull
    private static final String MODERN = "2026-07-28";

    /**
     * Writes and reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * How often the echo tool ran.
     */
    @NotNull
    private static final AtomicInteger RUNS = new AtomicInteger();

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * Writes settings and reads rows.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The connections.
     */
    @Autowired
    private AgentConnections connections;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

    /**
     * The build's facts, if the build wrote them.
     */
    @Autowired
    private ObjectProvider<BuildProperties> build;

    /**
     * The agent's access token.
     */
    private String token;

    /**
     * The agent's connection.
     */
    private UUID connection;

    /**
     * The granted project.
     */
    private UUID project;

    /**
     * Switches agents on, connects an agent and grants it a project.
     */
    @BeforeEach
    void connect() {
        AgentSignIn.agents(this.jdbc, true, true);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = UUID.fromString(browser.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Sonnenbach " + UUID.randomUUID()))).tree().get("id").asString());
        this.token = new AgentSignIn(this.port).connect(browser).access();
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        final AgentConnection newest = this.connections.of(admin.id()).stream()
                .filter(found -> !found.isRevoked()).reduce((first, second) ->
                        first.created().isAfter(second.created()) ? first : second).orElseThrow();
        this.connection = newest.id();
        this.connections.change(Actor.of(admin), this.connection, new ConnectionChange(null, null, null,
                new ConnectionGrant(List.of(new ProjectGrant(this.project.toString(), Optional.empty(),
                        Optional.empty(), Map.of(), false)))));
    }

    @Test
    @DisplayName("the handshake reports Parison's version from the build's facts, never a stand-in like 0")
    void version() {
        final Properties facts = new Properties();
        facts.setProperty("version", "1.4.2");
        assertThat(McpEndpointConfiguration.version(new BuildProperties(facts))).isEqualTo("1.4.2");
        assertThat(McpEndpointConfiguration.version(null)).isNotEqualTo("0").isNotBlank();
    }

    @Test
    @DisplayName("modern: server/discover names the revision, the tools capability and the instructions")
    void discover() {
        final HttpTestClient.Answer answer = this.modern("server/discover", Map.of(), null);

        assertThat(answer.status()).isEqualTo(200);
        final JsonNode result = answer.tree().get("result");
        assertThat(result.path("supportedVersions").toString()).contains(MODERN);
        assertThat(result.path("capabilities").has("tools")).isTrue();
        assertThat(result.path("instructions").asString()).contains("Parison holds the data of game projects");
        assertThat(result.path("_meta").path("io.modelcontextprotocol/serverInfo").path("name").asString())
                .isEqualTo("parison");
    }

    @Test
    @DisplayName("modern: tools/list lists the granted tools with truthful annotations, not to be cached")
    void modernList() {
        final JsonNode result = this.modern("tools/list", Map.of(), null).tree().get("result");

        final JsonNode echo = tool(result.path("tools"), "echo_read");
        assertThat(echo.path("title").asString()).isEqualTo("Echo");
        assertThat(echo.path("annotations").path("readOnlyHint").asBoolean()).isTrue();
        assertThat(echo.path("annotations").path("openWorldHint").asBoolean(true)).isFalse();
        assertThat(result.path("ttlMs").asLong(-1)).isZero();
        assertThat(result.path("cacheScope").asString()).isEqualTo("private");
    }

    @Test
    @DisplayName("modern: a call returns structured content and its JSON text, and is logged and recorded as use")
    void modernCall() {
        this.jdbc.sql("UPDATE agent_connection SET last_used_at = :at WHERE id = :id")
                .param("at", OffsetDateTime.ofInstant(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC))
                .param("id", this.connection).update();
        final int before = RUNS.get();

        final HttpTestClient.Answer answer = this.modern("tools/call", Map.of("name", "echo_read",
                "arguments", Map.of("text", "Schwert")), "echo_read");

        assertThat(answer.status()).isEqualTo(200);
        final JsonNode result = answer.tree().get("result");
        assertThat(result.path("isError").asBoolean(false)).isFalse();
        assertThat(result.path("structuredContent").path("text").asString()).isEqualTo("Schwert");
        assertThat(result.path("content").get(0).path("text").asString()).isEqualTo("{\"text\":\"Schwert\"}");
        assertThat(RUNS.get()).isEqualTo(before + 1);
        assertThat(this.jdbc.sql("SELECT COUNT(*) FROM agent_call WHERE connection_id = :id AND name = 'echo_read'"
                + " AND outcome = 'ok'").param("id", this.connection).query(Integer.class).single()).isEqualTo(1);
        final Instant used = this.connections.find(this.connection).orElseThrow().lastUsed();
        assertThat(used).isAfter(Instant.now().minus(Duration.ofMinutes(5)));
    }

    @Test
    @DisplayName("modern: arguments the schema refuses are a tool error and the tool never runs")
    void modernInvalidArguments() {
        final int before = RUNS.get();
        final JsonNode result = this.modern("tools/call", Map.of("name", "echo_read", "arguments",
                Map.of("text", 5)), "echo_read").tree().get("result");

        assertThat(result.path("isError").asBoolean()).isTrue();
        assertThat(result.path("content").get(0).path("text").asString()).startsWith("Invalid arguments");
        assertThat(RUNS.get()).isEqualTo(before);
    }

    @Test
    @DisplayName("modern: an unknown tool, an unknown method, a header mismatch and an unknown version are "
            + "protocol errors with their codes")
    void modernErrors() {
        final HttpTestClient.Answer unknownTool = this.modern("tools/call", Map.of("name", "nope_read",
                "arguments", Map.of()), "nope_read");
        assertThat(unknownTool.status()).isEqualTo(400);
        assertThat(unknownTool.tree().path("error").path("code").asInt()).isEqualTo(-32602);

        final HttpTestClient.Answer unknownMethod = this.modern("nothing/here", Map.of(), null);
        assertThat(unknownMethod.status()).isEqualTo(404);
        assertThat(unknownMethod.tree().path("error").path("code").asInt()).isEqualTo(-32601);

        final Map<String, String> headers = this.headers("tools/list", null, MODERN);
        headers.put("Mcp-Method", "tools/call");
        final HttpTestClient.Answer mismatch = this.post(this.body("tools/list", Map.of(), MODERN), headers);
        assertThat(mismatch.status()).isEqualTo(400);
        assertThat(mismatch.tree().path("error").path("code").asInt()).isEqualTo(-32020);

        final HttpTestClient.Answer version = this.post(this.body("tools/list", Map.of(), "2099-01-01"),
                this.headers("tools/list", null, "2099-01-01"));
        assertThat(version.status()).isEqualTo(400);
        assertThat(version.tree().path("error").path("code").asInt()).isEqualTo(-32022);
    }

    @Test
    @DisplayName("legacy: initialize agrees on the client's revision without a session, then lists and calls")
    void legacy() {
        final HttpTestClient.Answer initialized = this.post(JSON.writeValueAsString(Map.of("jsonrpc", "2.0",
                "id", 1, "method", "initialize", "params", Map.of("protocolVersion", "2025-06-18",
                        "capabilities", Map.of(), "clientInfo", Map.of("name", "test", "version", "1")))),
                this.legacyHeaders(null));
        assertThat(initialized.status()).isEqualTo(200);
        final JsonNode result = initialized.tree().get("result");
        assertThat(result.path("protocolVersion").asString()).isEqualTo("2025-06-18");
        assertThat(result.path("capabilities").has("tools")).isTrue();
        assertThat(result.path("serverInfo").path("name").asString()).isEqualTo("parison");
        assertThat(result.path("serverInfo").path("version").asString()).as("Parison's version, never a stand-in")
                .isNotEqualTo("0").isNotBlank().isEqualTo(McpEndpointConfiguration.version(this.build
                        .getIfAvailable()));

        assertThat(this.post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}",
                this.legacyHeaders("2025-06-18")).status()).isEqualTo(202);

        final JsonNode tools = this.legacy("tools/list", Map.of()).tree().path("result").path("tools");
        assertThat(tool(tools, "echo_read").path("annotations").path("readOnlyHint").asBoolean()).isTrue();

        final int before = RUNS.get();
        final JsonNode called = this.legacy("tools/call", Map.of("name", "echo_read", "arguments",
                Map.of("text", "Klinge"))).tree().path("result");
        assertThat(called.path("structuredContent").path("text").asString()).isEqualTo("Klinge");
        assertThat(RUNS.get()).isEqualTo(before + 1);

        final JsonNode invalid = this.legacy("tools/call", Map.of("name", "echo_read", "arguments", Map.of()))
                .tree().path("result");
        assertThat(invalid.path("isError").asBoolean()).isTrue();
        assertThat(RUNS.get()).isEqualTo(before + 1);

        assertThat(this.legacy("tools/call", Map.of("name", "nope_read")).tree().path("error").path("code")
                .asInt()).isEqualTo(-32602);
        assertThat(this.legacy("logging/setLevel", Map.of("level", "info")).tree().path("error").path("code")
                .asInt()).isEqualTo(-32601);
        assertThat(this.legacy("ping", Map.of()).tree().has("result")).isTrue();
    }

    @Test
    @DisplayName("GET and DELETE are 405, a browser origin is 403, and nothing runs")
    void verbsAndOrigins() {
        final HttpTestClient client = HttpTestClient.withToken(this.port, this.token);
        assertThat(client.send("GET", "/mcp", null).status()).isEqualTo(405);
        assertThat(client.send("DELETE", "/mcp", null).status()).isEqualTo(405);

        final int before = RUNS.get();
        final Map<String, String> headers = this.headers("tools/call", "echo_read", MODERN);
        headers.put("Origin", "https://evil.example.com");
        assertThat(this.post(this.body("tools/call", Map.of("name", "echo_read", "arguments",
                Map.of("text", "x")), MODERN), headers).status()).isEqualTo(403);
        assertThat(RUNS.get()).isEqualTo(before);
    }

    @Test
    @DisplayName("a session cookie and a personal API token never reach a tool")
    void otherCredentials() {
        final int before = RUNS.get();
        final String call = this.body("tools/call", Map.of("name", "echo_read", "arguments", Map.of("text", "x")),
                MODERN);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final Map<String, String> headers = this.headers("tools/call", "echo_read", MODERN);
        headers.remove("Authorization");
        assertThat(browser.send("POST", "/mcp", call, headers).status()).isEqualTo(401);

        final String personal = browser.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name",
                "CI"))).tree().get("text").stringValue();
        assertThat(HttpTestClient.withToken(this.port, personal).send("POST", "/mcp", call, headers).status())
                .isEqualTo(401);
        assertThat(RUNS.get()).isEqualTo(before);
    }

    /**
     * Sends a modern request.
     *
     * @param method the method
     * @param params the parameters, without {@code _meta}
     * @param name   the tool's name for {@code Mcp-Name}, or {@code null}
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer modern(@NotNull final String method,
                                         @NotNull final Map<String, Object> params,
                                         @Nullable final String name) {
        return this.post(this.body(method, params, MODERN), this.headers(method, name, MODERN));
    }

    /**
     * Sends a legacy request after the handshake.
     *
     * @param method the method
     * @param params the parameters
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer legacy(@NotNull final String method, @NotNull final Map<String, Object> params) {
        return this.post(JSON.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 7, "method", method,
                "params", params)), this.legacyHeaders("2025-06-18"));
    }

    /**
     * Builds a modern request body.
     *
     * @param method  the method
     * @param params  the parameters, without {@code _meta}
     * @param version the version in {@code _meta}
     * @return the body
     */
    @NotNull
    private String body(@NotNull final String method,
                        @NotNull final Map<String, Object> params,
                        @NotNull final String version) {
        final Map<String, Object> all = new LinkedHashMap<>(params);
        all.put("_meta", Map.of("io.modelcontextprotocol/protocolVersion", version,
                "io.modelcontextprotocol/clientCapabilities", Map.of(),
                "io.modelcontextprotocol/clientInfo", Map.of("name", "test", "version", "1")));
        return JSON.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 1, "method", method, "params", all));
    }

    /**
     * Builds the headers of a modern request.
     *
     * @param method  the method
     * @param name    the tool's name, or {@code null}
     * @param version the version
     * @return the headers, changeable
     */
    @NotNull
    private Map<String, String> headers(@NotNull final String method, @Nullable final String name,
                                        @NotNull final String version) {
        final Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + this.token);
        headers.put("Accept", "application/json, text/event-stream");
        headers.put("MCP-Protocol-Version", version);
        headers.put("Mcp-Method", method);
        if (name != null) {
            headers.put("Mcp-Name", name);
        }
        return headers;
    }

    /**
     * Builds the headers of a legacy request.
     *
     * @param version the agreed version, or {@code null} for the handshake
     * @return the headers
     */
    @NotNull
    private Map<String, String> legacyHeaders(@Nullable final String version) {
        final Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + this.token);
        headers.put("Accept", "application/json, text/event-stream");
        if (version != null) {
            headers.put("MCP-Protocol-Version", version);
        }
        return headers;
    }

    /**
     * Posts to the endpoint.
     *
     * @param body    the body
     * @param headers the headers
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer post(@NotNull final String body, @NotNull final Map<String, String> headers) {
        return new HttpTestClient(this.port).send("POST", "/mcp", body, headers);
    }

    /**
     * Finds a tool in a list.
     *
     * @param tools the list
     * @param name  the name
     * @return the tool
     */
    @NotNull
    private static JsonNode tool(@NotNull final JsonNode tools, @NotNull final String name) {
        for (final JsonNode tool : tools) {
            if (name.equals(tool.path("name").asString())) {
                return tool;
            }
        }
        throw new AssertionError("No tool " + name + " in " + tools);
    }

    /**
     * The test's tool.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Beans {

        /**
         * Creates the configuration.
         */
        Beans() {
        }

        /**
         * Returns a core tool that echoes its text and counts its runs.
         *
         * @return the tool
         */
        @NotNull
        @Bean
        CoreTool echoTool() {
            return new Echo();
        }
    }

    /**
     * Echoes its text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Echo implements CoreTool {

        /**
         * Creates the tool.
         */
        Echo() {
        }

        /**
         * Returns the tool.
         *
         * @return the tool
         */
        @NotNull
        @Override
        public RegisteredTool registered() {
            return new RegisteredTool("echo_read", "Echo", "Returns its text.", JSON.readTree("{\"type\":\"object\","
                    + "\"properties\":{\"text\":{\"type\":\"string\"}},\"required\":[\"text\"],"
                    + "\"additionalProperties\":false}"), JSON.readTree("{\"type\":\"object\",\"properties\":"
                    + "{\"text\":{\"type\":\"string\"}},\"required\":[\"text\"]}"), ToolIntent.READ, true, null);
        }

        /**
         * Echoes the text.
         *
         * @param call the call
         * @return the text
         */
        @NotNull
        @Override
        public ToolOutcome call(@NotNull final CoreToolCall call) {
            RUNS.incrementAndGet();
            final JsonNode structured = JSON.readTree("{\"text\":"
                    + JSON.writeValueAsString(call.arguments().path("text").asString()) + "}");
            return new ToolOutcome(false, structured, structured.toString(), EditCount.NONE);
        }
    }
}
