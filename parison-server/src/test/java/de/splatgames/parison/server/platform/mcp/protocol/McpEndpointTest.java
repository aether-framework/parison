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

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.testing.AgentFixtures;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link McpEndpoint}: who reaches an adapter, which adapter, and what a cancellation reaches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class McpEndpointTest {

    /**
     * The agent.
     */
    @NotNull
    private static final Actor AGENT = AgentFixtures.actor(AgentFixtures.person("aiko"),
            AgentFixtures.agent("Claude"));

    /**
     * The time of every request.
     */
    @NotNull
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneOffset.UTC);

    /**
     * Another agent.
     */
    @NotNull
    private static final Actor OTHER = AgentFixtures.actor(AgentFixtures.person("aiko"),
            AgentFixtures.agent("Lektor"));

    @Test
    @DisplayName("every request that does work takes one call of the budget, once; over it, it reaches no adapter")
    void budgetCoversEveryRequest() throws Exception {
        final Recording adapters = new Recording(null);
        final List<String> taken = new ArrayList<>();
        final AtomicInteger left = new AtomicInteger(4);
        final List<String> logged = new ArrayList<>();
        final McpEndpoint endpoint = new McpEndpoint(() -> Optional.of(AGENT), used -> { }, adapters,
                adapters, new InFlightCalls(), JsonMapper.builder().build(), new McpGuards(
                request -> true, connection -> {
                    taken.add(connection.toString());
                    return left.getAndDecrement() > 0 ? Optional.empty() : Optional.of("Wait a minute.");
                }, (agent, method, name, outcome, started) -> logged.add(method + " " + name + " " + outcome),
                CLOCK));

        for (final String method : List.of("initialize", "server/discover", "ping")) {
            endpoint.service(post(request(method, "{}")), new MockHttpServletResponse());
        }
        endpoint.service(post(cancel("3")), new MockHttpServletResponse());
        assertThat(taken).as("the handshake, ping and notifications take nothing").isEmpty();

        endpoint.service(post(request("tools/call", "{\"name\":\"x\"}")), new MockHttpServletResponse());
        assertThat(taken).as("a tool call takes its call where it runs, not twice").isEmpty();

        for (final String method : List.of("resources/list", "resources/read", "prompts/list", "prompts/get",
                "completion/complete", "tools/list")) {
            endpoint.service(post(request(method, "{\"uri\":\"parison://x\"}")), new MockHttpServletResponse());
        }
        assertThat(taken).hasSize(6).allMatch(AGENT.agent().connectionId().toString()::equals);
        assertThat(adapters.seen).as("the two requests over the budget reached no adapter").hasSize(3 + 1 + 4);
        assertThat(logged).containsExactly("resources/list parison://x ok", "prompts/list parison://x ok",
                "completion/complete parison://x limited", "tools/list parison://x limited");

        final MockHttpServletResponse refused = new MockHttpServletResponse();
        endpoint.service(post(request("resources/read", "{}")), refused);
        final JsonNode answer = JsonMapper.builder().build().readTree(refused.getContentAsString());
        assertThat(answer.get("id").intValue()).isEqualTo(5);
        assertThat(answer.get("error").get("code").intValue()).isEqualTo(McpEndpoint.LIMITED);
        assertThat(answer.get("error").get("message").stringValue()).isEqualTo("Wait a minute.");
        assertThat(logged).last().isEqualTo("resources/read  limited");
    }

    @Test
    @DisplayName("a browser request from a foreign origin is 403 and reaches no adapter; one without Origin is served")
    void origins() throws Exception {
        final Recording modern = new Recording(null);
        final McpEndpoint endpoint = new McpEndpoint(() -> Optional.of(AGENT), used -> { }, modern,
                modern, new InFlightCalls(), JsonMapper.builder().build(), new McpGuards(
                request -> "https://parison.example.com".equals(request.getHeader("Origin")),
                connection -> Optional.empty(), (agent, method, name, outcome, started) -> { }, CLOCK));

        for (final String origin : List.of("https://evil.example.com", "null", "https://parison.example.com.evil")) {
            final MockHttpServletRequest foreign = post(request("tools/list", "{}"));
            foreign.addHeader("Origin", origin);
            final MockHttpServletResponse response = new MockHttpServletResponse();
            endpoint.service(foreign, response);
            assertThat(response.getStatus()).as(origin).isEqualTo(403);
        }
        assertThat(modern.seen).isEmpty();

        final MockHttpServletRequest own = post(request("tools/list", "{}"));
        own.addHeader("Origin", "https://parison.example.com");
        endpoint.service(own, new MockHttpServletResponse());
        endpoint.service(post(request("tools/list", "{}")), new MockHttpServletResponse());
        assertThat(modern.seen).hasSize(2);
    }

    @Test
    @DisplayName("a request that does not act as an agent is 401 and reaches no adapter")
    void onlyAgents() throws Exception {
        final Recording modern = new Recording(null);
        final Recording legacy = new Recording(null);
        for (final Optional<Actor> who : List.of(Optional.<Actor>empty(),
                Optional.of(Actor.of(AgentFixtures.person("aiko"))))) {
            final McpEndpoint endpoint = new McpEndpoint(() -> who, used -> { }, modern, legacy,
                    new InFlightCalls(), JsonMapper.builder().build(), open());
            final MockHttpServletResponse response = new MockHttpServletResponse();
            endpoint.service(post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"), response);
            assertThat(response.getStatus()).isEqualTo(401);
        }
        assertThat(modern.seen).isEmpty();
        assertThat(legacy.seen).isEmpty();
    }

    @Test
    @DisplayName("requests go to the adapter of their generation, carrying the checked agent")
    void routes() throws Exception {
        final Recording modern = new Recording(null);
        final Recording legacy = new Recording(null);
        final McpEndpoint endpoint = endpoint(modern, legacy, new InFlightCalls(), used -> { });

        endpoint.service(post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{\"_meta\":"
                + "{\"io.modelcontextprotocol/protocolVersion\":\"2026-07-28\"}}}"), new MockHttpServletResponse());
        endpoint.service(post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}"),
                new MockHttpServletResponse());
        endpoint.service(post("not json"), new MockHttpServletResponse());

        assertThat(modern.seen).hasSize(2);
        assertThat(legacy.seen).hasSize(1);
        assertThat(modern.seen.getFirst().actor()).isEqualTo(AGENT);
    }

    @Test
    @DisplayName("GET and DELETE are 405; an oversized body is 413 and reaches no adapter")
    void verbsAndSize() throws Exception {
        final Recording modern = new Recording(null);
        final McpEndpoint endpoint = endpoint(modern, new Recording(null), new InFlightCalls(), used -> { });
        for (final String verb : List.of("GET", "DELETE")) {
            final MockHttpServletRequest request = new MockHttpServletRequest(verb, "/mcp");
            final MockHttpServletResponse response = new MockHttpServletResponse();
            endpoint.service(request, response);
            assertThat(response.getStatus()).isEqualTo(405);
        }
        final MockHttpServletRequest big = post("x".repeat(McpEndpoint.MAX_BODY + 1));
        final MockHttpServletResponse response = new MockHttpServletResponse();
        endpoint.service(big, response);
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(modern.seen).isEmpty();
    }

    @Test
    @DisplayName("notifications/cancelled cancels the named running call of the same connection only")
    void cancels() throws Exception {
        final InFlightCalls running = new InFlightCalls();
        final AtomicReference<Boolean> own = new AtomicReference<>();
        final AtomicReference<Boolean> foreign = new AtomicReference<>();
        final AtomicReference<McpEndpoint> self = new AtomicReference<>();
        final McpEndpoint otherAgent = new McpEndpoint(() -> Optional.of(OTHER), used -> { }, new Recording(null),
                new Recording(null), running, JsonMapper.builder().build(), open());
        final Recording legacy = new Recording(request -> {
            final RequestCancellation cancellation = request.cancellation();
            otherAgent.service(post(cancel("7")), new MockHttpServletResponse());
            foreign.set(cancellation.cancelled());
            final MockHttpServletResponse accepted = new MockHttpServletResponse();
            self.get().service(post(cancel("7")), accepted);
            assertThat(accepted.getStatus()).isEqualTo(202);
            own.set(cancellation.cancelled());
        });
        self.set(endpoint(new Recording(null), legacy, running, used -> { }));

        self.get().service(post("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/call\",\"params\":{\"name\":"
                + "\"x\"}}"), new MockHttpServletResponse());

        assertThat(foreign.get()).as("another connection cannot cancel the call").isFalse();
        assertThat(own.get()).isTrue();
        assertThat(running.size()).as("the call left the registry when it ended").isZero();
    }

    @Test
    @DisplayName("a call with an access token records the use; one with a connection key leaves that to the key")
    void recordsUse() throws Exception {
        final List<UUID> used = new ArrayList<>();
        final McpEndpoint endpoint = endpoint(new Recording(null), new Recording(null), new InFlightCalls(),
                used::add);

        final MockHttpServletRequest token = post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");
        token.addHeader("Authorization", "Bearer mcp_at_abc");
        endpoint.service(token, new MockHttpServletResponse());
        final MockHttpServletRequest key = post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");
        key.addHeader("Authorization", "Bearer mcp_key_abc");
        endpoint.service(key, new MockHttpServletResponse());

        assertThat(used).containsExactly(AGENT.agent().connectionId());
        assertThat(McpEndpoint.keyed(key)).isTrue();
        assertThat(McpEndpoint.keyed(token)).isFalse();
    }

    /**
     * Builds an endpoint for the agent.
     *
     * @param modern  the modern adapter
     * @param legacy  the legacy adapter
     * @param running the running calls
     * @param uses    records uses
     * @return the endpoint
     */
    @NotNull
    private static McpEndpoint endpoint(@NotNull final HttpServlet modern,
                                        @NotNull final HttpServlet legacy,
                                        @NotNull final InFlightCalls running,
                                        @NotNull final Consumer<UUID> uses) {
        return new McpEndpoint(() -> Optional.of(AGENT), uses, modern, legacy, running,
                JsonMapper.builder().build(), open());
    }

    /**
     * Returns guards that admit every origin and every call and log nothing.
     *
     * @return the guards
     */
    @NotNull
    private static McpGuards open() {
        return new McpGuards(request -> true, connection -> Optional.empty(), (agent, method, name, outcome,
                started) -> { }, CLOCK);
    }

    /**
     * Builds a modern request with id 5.
     *
     * @param method the method
     * @param params the parameters as JSON
     * @return the body
     */
    @NotNull
    private static String request(@NotNull final String method, @NotNull final String params) {
        return "{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"" + method + "\",\"params\":" + params + "}";
    }

    /**
     * Builds a cancellation of a request.
     *
     * @param id the request id as JSON
     * @return the body
     */
    @NotNull
    private static String cancel(@NotNull final String id) {
        return "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\",\"params\":{\"requestId\":" + id + "}}";
    }

    /**
     * Builds a POST to the endpoint.
     *
     * @param body the body
     * @return the request
     */
    @NotNull
    private static MockHttpServletRequest post(@NotNull final String body) {
        final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    /**
     * What an adapter does with a request in a test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Step {

        /**
         * Handles a request.
         *
         * @param request the endpoint's request
         * @throws Exception if the test fails
         */
        void run(@NotNull final McpRequest request) throws Exception;
    }

    /**
     * An adapter that records what reached it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Recording extends HttpServlet {

        /**
         * Never serialized.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * The requests that reached it.
         */
        @NotNull
        private final transient List<McpRequest> seen = new ArrayList<>();

        /**
         * What to do with each, or {@code null} for nothing.
         */
        @Nullable
        private final transient Step step;

        /**
         * Creates the adapter.
         *
         * @param step what to do with each request, or {@code null}
         */
        Recording(@Nullable final Step step) {
            this.step = step;
        }

        /**
         * Records a request.
         *
         * @param request  the request
         * @param response the response
         * @throws IOException never
         */
        @Override
        protected void service(@NotNull final HttpServletRequest request,
                               @NotNull final HttpServletResponse response) throws IOException {
            final McpRequest seen = (McpRequest) request.getAttribute(McpRequest.KEY);
            this.seen.add(seen);
            if (this.step != null) {
                try {
                    this.step.run(seen);
                } catch (final Exception failure) {
                    throw new IOException(failure);
                }
            }
        }
    }
}
