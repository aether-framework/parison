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

package de.splatgames.parison.server.testing;

import de.splatgames.parison.server.common.actor.Actors;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.identity.agent.authorization.IssuerResponses;
import de.splatgames.parison.server.identity.agent.authorization.resource.AgentAuthentication;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import jakarta.servlet.Filter;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Signs agents in over real HTTP, step by step, the way a client and a person's browser do: registering the client,
 * the authorization request with PKCE, the consent through the server's API, the code and the token request.
 *
 * <p>Every step returns the raw answer, so a test can stop at any step and check a refusal. {@link #connect} runs the
 * whole way for tests that only need a working token. The rig expects the beans of {@link Beans}: connections and
 * keys in memory, and a probe at {@code /mcp} that answers who the request acts as.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentSignIn {

    /**
     * Claude's callback, which the default allowlist admits.
     */
    @NotNull
    public static final String CLAUDE_CALLBACK = "https://claude.ai/api/mcp/auth_callback";

    /**
     * Cursor's web callback, which the default allowlist admits.
     */
    @NotNull
    public static final String CURSOR_CALLBACK = "https://www.cursor.com/agents/mcp/oauth/callback";

    /**
     * Cursor's desktop callback on a fixed loopback port.
     */
    @NotNull
    public static final String CURSOR_DESKTOP_CALLBACK = "http://localhost:8787/callback";

    /**
     * Reads JSON.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Makes verifiers.
     */
    @NotNull
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * The port of the server.
     */
    private final int port;

    /**
     * Creates the rig.
     *
     * @param port the port of the server
     */
    public AgentSignIn(final int port) {
        this.port = port;
    }

    /**
     * Returns the server's own address as the tests reach it.
     *
     * @return the origin, without a trailing slash
     */
    @NotNull
    public String origin() {
        return "http://localhost:" + this.port;
    }

    /**
     * Returns the agents' endpoint as the tests reach it, which is the resource tokens are bound to.
     *
     * @return the address
     */
    @NotNull
    public String resource() {
        return this.origin() + "/mcp";
    }

    /**
     * Switches agents on or off for the installation, and optionally self-registration and connection keys, by
     * writing the settings directly.
     *
     * @param jdbc         the database
     * @param enabled      whether agents may connect
     * @param registration whether clients may register themselves
     */
    public static void agents(@NotNull final JdbcClient jdbc, final boolean enabled, final boolean registration) {
        setting(jdbc, "agents.enabled", Boolean.toString(enabled));
        setting(jdbc, "agents.dynamic-registration", Boolean.toString(registration));
    }

    /**
     * Writes one server setting directly.
     *
     * @param jdbc  the database
     * @param name  the setting
     * @param value its value
     */
    public static void setting(@NotNull final JdbcClient jdbc,
                               @NotNull final String name,
                               @NotNull final String value) {
        jdbc.sql("DELETE FROM server_setting WHERE name = :name").param("name", name).update();
        jdbc.sql("INSERT INTO server_setting (name, setting_value, updated_at) VALUES (:name, :value, "
                + "CURRENT_TIMESTAMP)").param("name", name).param("value", value).update();
    }

    /**
     * Returns a fresh PKCE code verifier.
     *
     * @return the verifier, 43 characters
     */
    @NotNull
    public static String verifier() {
        final byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Returns the S256 challenge of a verifier.
     *
     * @param verifier the verifier
     * @return the challenge
     */
    @NotNull
    public static String challenge(@NotNull final String verifier) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Registers a public client.
     *
     * @param name      the client's name
     * @param redirects its redirect addresses
     * @return the answer
     */
    @NotNull
    public HttpTestClient.Answer register(@NotNull final String name, @NotNull final String... redirects) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("client_name", name);
        body.put("redirect_uris", List.of(redirects));
        body.put("grant_types", List.of("authorization_code", "refresh_token"));
        body.put("response_types", List.of("code"));
        body.put("token_endpoint_auth_method", "none");
        return this.register(body);
    }

    /**
     * Registers a client with any metadata.
     *
     * @param metadata the registration request
     * @return the answer
     */
    @NotNull
    public HttpTestClient.Answer register(@NotNull final Map<String, Object> metadata) {
        return new HttpTestClient(this.port).send("POST", "/oauth2/register", HttpTestClient.json(metadata));
    }

    /**
     * Registers a public client and returns its id.
     *
     * @param name      the client's name
     * @param redirects its redirect addresses
     * @return the client id
     * @throws AssertionError if registering fails
     */
    @NotNull
    public String registered(@NotNull final String name, @NotNull final String... redirects) {
        final HttpTestClient.Answer answer = this.register(name, redirects);
        if (answer.status() != 201) {
            throw new AssertionError("Registering failed: " + answer.status() + " " + answer.body());
        }
        return answer.tree().get("client_id").stringValue();
    }

    /**
     * Returns the path and query of an authorization request with PKCE S256 and the resource.
     *
     * @param clientId the client
     * @param redirect the redirect address
     * @param verifier the verifier whose challenge goes along
     * @param extra    more parameters, which replace the defaults of the same name; a {@code null} value drops one
     * @return the path with its query
     */
    @NotNull
    public String authorizePath(@NotNull final String clientId,
                                @NotNull final String redirect,
                                @NotNull final String verifier,
                                @NotNull final Map<String, String> extra) {
        final Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("response_type", "code");
        parameters.put("client_id", clientId);
        parameters.put("redirect_uri", redirect);
        parameters.put("scope", "parison:read parison:write");
        parameters.put("state", "client-state-" + UUID.randomUUID());
        parameters.put("code_challenge", challenge(verifier));
        parameters.put("code_challenge_method", "S256");
        parameters.put("resource", this.resource());
        extra.forEach((key, value) -> {
            if (value == null) {
                parameters.remove(key);
            } else {
                parameters.put(key, value);
            }
        });
        return "/oauth2/authorize?" + form(parameters);
    }

    /**
     * Sends an authorization request from a browser.
     *
     * @param browser the person's browser
     * @param path    the path with its query
     * @return the answer, a redirect in every case the protocol defines
     */
    @NotNull
    public static HttpResponse<byte[]> get(@NotNull final HttpTestClient browser, @NotNull final String path) {
        return browser.fetch("GET", path, null, Map.of("Accept", "text/html"));
    }

    /**
     * Posts a form.
     *
     * @param client the client or browser
     * @param path   the path
     * @param fields the fields; a name may repeat
     * @return the answer
     */
    @NotNull
    public static HttpResponse<byte[]> post(@NotNull final HttpTestClient client,
                                            @NotNull final String path,
                                            @NotNull final List<Map.Entry<String, String>> fields) {
        final StringBuilder body = new StringBuilder();
        for (final Map.Entry<String, String> field : fields) {
            if (!body.isEmpty()) {
                body.append('&');
            }
            body.append(URLEncoder.encode(field.getKey(), StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8));
        }
        return client.fetch("POST", path, body.toString(), Map.of("Content-Type",
                "application/x-www-form-urlencoded", "Accept", "application/json, text/html"));
    }

    /**
     * Posts a form as the consent page does: with the header that asks for the address back to the client as JSON
     * instead of a redirect.
     *
     * @param client the client or browser
     * @param path   the path
     * @param fields the fields; a name may repeat
     * @return the answer
     */
    @NotNull
    public static HttpResponse<byte[]> handBack(@NotNull final HttpTestClient client,
                                                @NotNull final String path,
                                                @NotNull final List<Map.Entry<String, String>> fields) {
        return client.fetch("POST", path, form(fields), Map.of("Content-Type", "application/x-www-form-urlencoded",
                "Accept", "application/json", IssuerResponses.HAND_BACK_HEADER, IssuerResponses.HAND_BACK_JSON));
    }

    /**
     * Encodes form fields as {@code application/x-www-form-urlencoded}.
     *
     * @param fields the fields; a name may repeat
     * @return the body
     */
    @NotNull
    private static String form(@NotNull final List<Map.Entry<String, String>> fields) {
        final StringBuilder body = new StringBuilder();
        for (final Map.Entry<String, String> field : fields) {
            if (!body.isEmpty()) {
                body.append('&');
            }
            body.append(URLEncoder.encode(field.getKey(), StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8));
        }
        return body.toString();
    }

    /**
     * Returns the query parameters of an address, the first value of each.
     *
     * @param address the address
     * @return the parameters
     */
    @NotNull
    public static Map<String, String> query(@NotNull final String address) {
        final Map<String, String> parameters = new LinkedHashMap<>();
        final String query = URI.create(address).getRawQuery();
        if (query == null) {
            return parameters;
        }
        for (final String pair : query.split("&", -1)) {
            final int equals = pair.indexOf('=');
            final String name = URLDecoder.decode(equals < 0 ? pair : pair.substring(0, equals),
                    StandardCharsets.UTF_8);
            final String value = equals < 0 ? "" : URLDecoder.decode(pair.substring(equals + 1),
                    StandardCharsets.UTF_8);
            parameters.putIfAbsent(name, value);
        }
        return parameters;
    }

    /**
     * Returns the {@code Location} header of an answer.
     *
     * @param response the answer
     * @return the header, or the empty string
     */
    @NotNull
    public static String location(@NotNull final HttpResponse<?> response) {
        return response.headers().firstValue("Location").orElse("");
    }

    /**
     * Describes the pending consent of a state through the server's API.
     *
     * @param browser the person's browser
     * @param state   the server's state from the consent page's address
     * @return the answer
     */
    @NotNull
    public static HttpTestClient.Answer describe(@NotNull final HttpTestClient browser, @NotNull final String state) {
        return browser.send("GET", "/api/v1/agents/consent?state=" + URLEncoder.encode(state, StandardCharsets.UTF_8),
                null);
    }

    /**
     * Gives consent through the server's API with a default answer: named "Claude", not a participant of its own,
     * accepting all, no project granted.
     *
     * @param browser the person's browser
     * @param state   the server's state
     * @return the answer
     */
    @NotNull
    public static HttpTestClient.Answer consent(@NotNull final HttpTestClient browser, @NotNull final String state) {
        return browser.send("POST", "/api/v1/agents/consent", HttpTestClient.json(Map.of("state", state,
                "name", "Claude", "ownParticipant", false, "mode", "ACCEPT_ALL",
                "grant", Map.of("projects", List.of()))));
    }

    /**
     * Turns a form the consent API returned into fields to post.
     *
     * @param form the form, with {@code fields} as name and value pairs
     * @return the fields
     */
    @NotNull
    public static List<Map.Entry<String, String>> fields(@NotNull final JsonNode form) {
        final List<Map.Entry<String, String>> fields = new ArrayList<>();
        for (final JsonNode field : form.get("fields")) {
            fields.add(Map.entry(field.get("name").stringValue(), field.get("value").stringValue()));
        }
        return fields;
    }

    /**
     * Exchanges a code for tokens as a public client.
     *
     * @param clientId the client
     * @param code     the code
     * @param redirect the redirect address of the request
     * @param verifier the PKCE verifier, or {@code null} to leave it out
     * @param resource the resource, or {@code null} to leave it out
     * @return the answer
     */
    @NotNull
    public HttpResponse<byte[]> token(@NotNull final String clientId,
                                      @NotNull final String code,
                                      @NotNull final String redirect,
                                      @Nullable final String verifier,
                                      @Nullable final String resource) {
        final List<Map.Entry<String, String>> fields = new ArrayList<>(List.of(
                Map.entry("grant_type", "authorization_code"), Map.entry("code", code),
                Map.entry("redirect_uri", redirect), Map.entry("client_id", clientId)));
        if (verifier != null) {
            fields.add(Map.entry("code_verifier", verifier));
        }
        if (resource != null) {
            fields.add(Map.entry("resource", resource));
        }
        return post(new HttpTestClient(this.port), "/oauth2/token", fields);
    }

    /**
     * Refreshes as a public client.
     *
     * @param clientId the client
     * @param refresh  the refresh token
     * @param resource the resource, or {@code null} to leave it out
     * @return the answer
     */
    @NotNull
    public HttpResponse<byte[]> refresh(@NotNull final String clientId,
                                        @NotNull final String refresh,
                                        @Nullable final String resource) {
        final List<Map.Entry<String, String>> fields = new ArrayList<>(List.of(
                Map.entry("grant_type", "refresh_token"), Map.entry("refresh_token", refresh),
                Map.entry("client_id", clientId)));
        if (resource != null) {
            fields.add(Map.entry("resource", resource));
        }
        return post(new HttpTestClient(this.port), "/oauth2/token", fields);
    }

    /**
     * Runs the authorization request and the consent, up to the redirect back to the client.
     *
     * @param browser  the logged-in browser of the person
     * @param clientId the client
     * @param redirect the redirect address
     * @param verifier the verifier
     * @return the address the browser is sent back to, with the code
     * @throws AssertionError if a step fails
     */
    @NotNull
    public String authorize(@NotNull final HttpTestClient browser,
                            @NotNull final String clientId,
                            @NotNull final String redirect,
                            @NotNull final String verifier) {
        return this.authorize(browser, clientId, redirect, verifier, Map.of());
    }

    /**
     * Runs authorization and consent in a browser with more parameters, and returns the redirect with the code.
     *
     * @param browser  the logged-in browser of the person
     * @param clientId the client
     * @param redirect the redirect address
     * @param verifier the verifier
     * @param extra    more parameters, as {@link #authorizePath} takes them
     * @return the address the browser is sent back to, with the code
     * @throws AssertionError if a step fails
     */
    @NotNull
    public String authorize(@NotNull final HttpTestClient browser,
                            @NotNull final String clientId,
                            @NotNull final String redirect,
                            @NotNull final String verifier,
                            @NotNull final Map<String, String> extra) {
        final HttpResponse<byte[]> asked = get(browser, this.authorizePath(clientId, redirect, verifier, extra));
        final String consentPage = location(asked);
        if (asked.statusCode() != 302 || !consentPage.contains("/connect?")) {
            throw new AssertionError("No consent page: " + asked.statusCode() + " " + consentPage);
        }
        final String state = query(consentPage).get("state");
        final HttpTestClient.Answer consented = consent(browser, Objects.requireNonNull(state, "state"));
        if (consented.status() != 200) {
            throw new AssertionError("Consent failed: " + consented.status() + " " + consented.body());
        }
        final HttpResponse<byte[]> decided = post(browser, consented.tree().get("action").stringValue(),
                fields(consented.tree()));
        if (decided.statusCode() != 302 || !location(decided).startsWith(redirect)) {
            throw new AssertionError("No code: " + decided.statusCode() + " " + location(decided) + " "
                    + new String(decided.body(), StandardCharsets.UTF_8));
        }
        return location(decided);
    }

    /**
     * Connects a client for a logged-in person, the whole way.
     *
     * @param browser the logged-in browser of the person
     * @return the tokens
     * @throws AssertionError if a step fails
     */
    @NotNull
    public Tokens connect(@NotNull final HttpTestClient browser) {
        return this.connect(browser, "parison:read parison:write");
    }

    /**
     * Connects a client for a logged-in person, the whole way, asking for some scopes.
     *
     * @param browser the logged-in browser of the person
     * @param scope   the scopes the client asks for, separated by spaces
     * @return the tokens
     * @throws AssertionError if a step fails
     */
    @NotNull
    public Tokens connect(@NotNull final HttpTestClient browser, @NotNull final String scope) {
        final String clientId = this.registered("Claude", CLAUDE_CALLBACK);
        final String verifier = verifier();
        final String back = this.authorize(browser, clientId, CLAUDE_CALLBACK, verifier, Map.of("scope", scope));
        final HttpResponse<byte[]> answer = this.token(clientId, query(back).get("code"), CLAUDE_CALLBACK, verifier,
                this.resource());
        if (answer.statusCode() != 200) {
            throw new AssertionError("Token failed: " + answer.statusCode() + " "
                    + new String(answer.body(), StandardCharsets.UTF_8));
        }
        final JsonNode tokens = MAPPER.readTree(answer.body());
        return new Tokens(clientId, tokens.get("access_token").stringValue(),
                tokens.get("refresh_token").stringValue());
    }

    /**
     * Calls the agents' endpoint with a bearer token.
     *
     * @param token the token
     * @return the answer
     */
    @NotNull
    public HttpTestClient.Answer mcp(@NotNull final String token) {
        return HttpTestClient.withToken(this.port, token).send("POST", "/mcp", "{}");
    }

    /**
     * Reads a JSON body.
     *
     * @param response the answer
     * @return the tree
     */
    @NotNull
    public static JsonNode json(@NotNull final HttpResponse<byte[]> response) {
        return MAPPER.readTree(response.body());
    }

    /**
     * The tokens of a connected client.
     *
     * @param clientId the client
     * @param access   the access token
     * @param refresh  the refresh token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Tokens(@NotNull String clientId, @NotNull String access, @NotNull String refresh) {
    }

    /**
     * Encodes parameters as a query.
     *
     * @param parameters the parameters
     * @return the query, without {@code ?}
     */
    @NotNull
    private static String form(@NotNull final Map<String, String> parameters) {
        final StringBuilder query = new StringBuilder();
        parameters.forEach((key, value) -> {
            if (!query.isEmpty()) {
                query.append('&');
            }
            query.append(URLEncoder.encode(key, StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        });
        return query.toString();
    }

    /**
     * The beans the rig needs: connections and keys in memory, and a probe at {@code /mcp}.
     *
     * <p>The probe stands behind the security filters and answers {@code 200} with the person and the connection the
     * request acts as, read from its {@link AgentAuthentication}, the agent {@link Actors} reports and the agent a
     * write would record ({@link Attribution#forPerson}); it ends the request, so whatever serves {@code /mcp}
     * otherwise is never reached.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    public static class Beans {

        /**
         * Creates the configuration.
         */
        public Beans() {
        }

        /**
         * Returns the connections.
         *
         * @return the connections in memory
         */
        @NotNull
        @Bean
        @Primary
        public InMemoryAgentConnections inMemoryAgentConnections() {
            return new InMemoryAgentConnections();
        }

        /**
         * Returns the keys.
         *
         * @param connections the connections
         * @return the keys in memory
         */
        @NotNull
        @Bean
        @Primary
        public InMemoryConnectionKeys inMemoryConnectionKeys(@NotNull final AgentConnections connections) {
            return new InMemoryConnectionKeys(connections);
        }

        /**
         * Returns the probe at {@code /mcp}.
         *
         * @param actors reads who acts, as every write does
         * @return the registration, after the security filters
         */
        @NotNull
        @Bean
        public FilterRegistrationBean<Filter> mcpProbe(@NotNull final Actors actors) {
            final FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>(
                    (request, response, chain) -> {
                        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
                        if (!(authentication instanceof final AgentAuthentication agent)) {
                            throw new IllegalStateException("Reached /mcp without an agent: " + authentication);
                        }
                        final AgentRef acting = actors.current().agent();
                        final UUID attributed = Attribution.forPerson(actors.current().person().id()).connectionId();
                        response.setContentType("application/json");
                        response.getWriter().write(HttpTestClient.json(Map.of(
                                "person", agent.getName(),
                                "connection", agent.agent().connectionId().toString(),
                                "agent", agent.agent().name(),
                                "actorAgent", acting == null ? "" : acting.connectionId().toString(),
                                "attribution", attributed == null ? "" : attributed.toString())));
                    });
            registration.addUrlPatterns("/mcp");
            registration.setOrder(0);
            return registration;
        }
    }
}
