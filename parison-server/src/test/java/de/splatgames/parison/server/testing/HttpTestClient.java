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

import de.splatgames.parison.module.api.testing.Patience;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Talks to a server under test like a browser or a tool: it keeps cookies, sends the CSRF token with every changing
 * request, or sends a personal API token instead; every request is bounded in time.
 *
 * <p>An instance is one browser with its own cookies; it is confined to one test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HttpTestClient {

    /**
     * The password every test account gets.
     */
    public static final String PASSWORD = "correct horse battery";

    /**
     * The bound of every connection attempt and request, so a hanging server fails the test.
     */
    private static final Duration TIMEOUT = Patience.of(Duration.ofSeconds(10));

    /**
     * The bound of a request for the OpenAPI document. The first one in a server builds the whole document from every
     * controller and record, which takes 1.1 to 1.4 s on an idle machine and above 10 s while the full build runs its
     * H2 and PostgreSQL test runs side by side; later ones are read from the server's cache. Building it once at
     * startup instead would put that second into each of the sixty-odd test servers, most of which never ask for it,
     * so the one request that builds it is bounded in proportion to that work.
     */
    private static final Duration API_DOCS_TIMEOUT = Patience.of(Duration.ofSeconds(60));

    /**
     * Parses and writes JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The address of the server, such as {@code http://localhost:12345}.
     */
    @NotNull
    private final String base;

    /**
     * The cookies of this browser.
     */
    @NotNull
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);

    /**
     * The client, sharing the cookies.
     */
    @NotNull
    private final HttpClient client;

    /**
     * The API token sent instead of cookies, or {@code null} to act as a browser.
     */
    @Nullable
    private final String token;

    /**
     * Whether changing requests carry the CSRF header; off only to test the CSRF protection.
     */
    private boolean sendCsrf = true;

    /**
     * The bound of an ordinary request of this client.
     */
    @NotNull
    private Duration timeout = TIMEOUT;

    /**
     * Gives the requests of this client a longer bound than {@link #TIMEOUT}, for the one test that sends a request
     * whose work is large by design.
     *
     * @param bound the bound of an ordinary request
     * @return this client
     */
    @NotNull
    public HttpTestClient allowing(@NotNull final Duration bound) {
        this.timeout = bound;
        return this;
    }

    /**
     * Creates a browser for a server on a local port.
     *
     * @param port the port
     */
    public HttpTestClient(final int port) {
        this(port, null);
    }

    /**
     * Creates a client for a server on a local port.
     *
     * @param port  the port
     * @param token the API token to send, or {@code null} to act as a browser
     */
    private HttpTestClient(final int port, @Nullable final String token) {
        this.base = "http://localhost:" + port;
        this.token = token;
        // HTTP/1.1, as the server speaks it: without it the client asks every new connection to upgrade to HTTP/2.
        // The client's own work, reading an answer and completing its future, runs on its selector thread instead of
        // being handed to a pool: a test sends thousands of requests one after the other, and two handoffs per
        // request took about a fifth of a test's time. No handler of the tests blocks, so the thread is never held.
        this.client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).executor(Runnable::run)
                .connectTimeout(TIMEOUT).cookieHandler(this.cookies).build();
    }

    /**
     * Returns a tool client that sends an API token and no cookies.
     *
     * @param port  the port
     * @param token the token text
     * @return the client
     */
    @NotNull
    public static HttpTestClient withToken(final int port, @NotNull final String token) {
        return new HttpTestClient(port, token);
    }

    /**
     * Returns a browser with the same cookies that omits the CSRF header, like a forged request from another site.
     *
     * @param browser the browser whose cookies the forged requests carry
     * @return the forging browser
     */
    @NotNull
    public static HttpTestClient withoutCsrf(@NotNull final HttpTestClient browser) {
        final HttpTestClient forger = new HttpTestClient(Integer.parseInt(browser.base.substring(
                browser.base.lastIndexOf(':') + 1)), null);
        for (final HttpCookie cookie : browser.cookies.getCookieStore().getCookies()) {
            forger.cookies.getCookieStore().add(URI.create(browser.base), cookie);
        }
        forger.sendCsrf = false;
        return forger;
    }

    /**
     * Makes sure the server has its administrator {@code admin} and logs this browser in as {@code admin}.
     *
     * @return this browser
     */
    @NotNull
    public HttpTestClient loginAsAdministrator() {
        if (this.send("GET", "/api/v1/setup", null).tree().get("required").booleanValue()) {
            final Answer setup = this.send("POST", "/api/v1/setup", json(Map.of("username", "admin",
                    "displayName", "Administrator", "password", PASSWORD)));
            if (setup.status() != 201 && setup.status() != 409) {
                throw new AssertionError("Setup failed: " + setup.body());
            }
        }
        return this.login("admin");
    }

    /**
     * Logs this browser in.
     *
     * @param username the login name; the password is {@link #PASSWORD}
     * @return this browser
     */
    @NotNull
    public HttpTestClient login(@NotNull final String username) {
        this.send("GET", "/api/v1/setup", null);
        final Answer login = this.send("POST", "/api/v1/session", json(Map.of("username", username,
                "password", PASSWORD)));
        if (login.status() != 200) {
            throw new AssertionError("Login of " + username + " failed: " + login.body());
        }
        return this;
    }

    /**
     * Creates an account as administrator, if it does not exist yet, and returns a new browser logged in as it.
     *
     * @param port     the port
     * @param username the login name; the password is {@link #PASSWORD}
     * @return a browser logged in as the account
     */
    @NotNull
    public HttpTestClient createUser(final int port, @NotNull final String username) {
        final Answer created = this.send("POST", "/api/v1/users", json(Map.of("username", username,
                "displayName", username, "password", PASSWORD)));
        if (created.status() != 201 && created.status() != 409) {
            throw new AssertionError("Creating " + username + " failed: " + created.body());
        }
        return new HttpTestClient(port).login(username);
    }

    /**
     * Sends a request.
     *
     * @param method the HTTP method
     * @param path   the absolute path
     * @param body   the JSON body, or {@code null} for none
     * @return the answer
     */
    @NotNull
    public Answer send(@NotNull final String method, @NotNull final String path, @Nullable final String body) {
        return this.send(method, path, body, Map.of());
    }

    /**
     * Sends a request and returns the whole response with its body as bytes and its headers, for content that is
     * not JSON.
     *
     * @param method  the HTTP method
     * @param path    the absolute path
     * @param body    the JSON body, or {@code null} for none
     * @param headers further request headers, which replace the client's own of the same name
     * @return the response
     */
    @NotNull
    public HttpResponse<byte[]> fetch(@NotNull final String method,
                                      @NotNull final String path,
                                      @Nullable final String body,
                                      @NotNull final Map<String, String> headers) {
        final HttpRequest.Builder request = this.request(method, path, "*/*");
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        headers.forEach(request::setHeader);
        return this.exchange(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    /**
     * Sends a JSON body without announcing its length, so it travels in chunks and the server learns its size only
     * while reading it.
     *
     * @param method the HTTP method
     * @param path   the absolute path
     * @param body   the JSON body
     * @return the answer
     */
    @NotNull
    public Answer sendUnsized(@NotNull final String method, @NotNull final String path, @NotNull final byte[] body) {
        final HttpRequest.Builder request = this.request(method, path, "application/json, application/problem+json")
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)));
        final HttpResponse<String> response = this.exchange(request, HttpResponse.BodyHandlers.ofString());
        return new Answer(response.statusCode(), response.headers().firstValue("Content-Type").orElse(""),
                response.headers().firstValue("Location").orElse(""), response.body());
    }

    /**
     * Sends a request with further headers, which replace the client's own headers of the same name.
     *
     * @param method  the HTTP method
     * @param path    the absolute path
     * @param body    the JSON body, or {@code null} for none
     * @param headers the further headers
     * @return the answer
     */
    @NotNull
    public Answer send(@NotNull final String method,
                       @NotNull final String path,
                       @Nullable final String body,
                       @NotNull final Map<String, String> headers) {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.base + path))
                .timeout(this.timeoutFor(path)).header("Accept", "application/json, application/problem+json");
        if (this.token != null) {
            request.header("Authorization", "Bearer " + this.token);
        } else if (this.sendCsrf && !method.equals("GET")) {
            final String csrf = this.cookie("XSRF-TOKEN");
            if (csrf != null) {
                request.header("X-XSRF-TOKEN", csrf);
            }
        }
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        headers.forEach(request::setHeader);
        try {
            final HttpResponse<String> response = this.client.send(request.build(),
                    HttpResponse.BodyHandlers.ofString());
            return new Answer(response.statusCode(), response.headers().firstValue("Content-Type").orElse(""),
                    response.headers().firstValue("Location").orElse(""), response.body());
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the server", exception);
        }
    }

    /**
     * Sends a request without a body and returns the whole response, headers included.
     *
     * @param method  the HTTP method
     * @param path    the absolute path, sent as given, still encoded
     * @param headers further request headers
     * @return the response with its body as text
     */
    @NotNull
    public HttpResponse<String> exchange(@NotNull final String method,
                                         @NotNull final String path,
                                         @NotNull final Map<String, String> headers) {
        final HttpRequest.Builder request = this.request(method, path, "*/*");
        headers.forEach(request::header);
        request.method(method, HttpRequest.BodyPublishers.noBody());
        return this.exchange(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Opens a streaming GET request, such as a server-sent event stream, without waiting for its end.
     *
     * <p>The caller reads the lines from the response's body and cancels the future when done.
     *
     * @param path the absolute path
     * @return the response, completed once the headers arrived; its body yields the lines as they come
     */
    @NotNull
    public CompletableFuture<HttpResponse<Stream<String>>> stream(
            @NotNull final String path) {
        final HttpRequest.Builder request = this.request("GET", path, "text/event-stream");
        return this.client.sendAsync(request.GET().timeout(Patience.of(Duration.ofMinutes(1))).build(),
                HttpResponse.BodyHandlers.ofLines());
    }

    /**
     * Opens a WebSocket with this browser's cookies, or with its API token if it has one, without waiting for it.
     *
     * @param path        the absolute path with its query, such as {@code /api/v1/live?csrf=...}
     * @param subprotocol the subprotocol to ask for, or {@code null} for none
     * @param headers     further handshake headers, such as {@code Origin}
     * @param listener    hears the socket's messages and its close
     * @return the socket, completed once the handshake succeeded; it fails with the handshake's response otherwise
     */
    @NotNull
    public CompletableFuture<WebSocket> webSocket(@NotNull final String path,
                                                  @Nullable final String subprotocol,
                                                  @NotNull final Map<String, String> headers,
                                                  @NotNull final WebSocket.Listener listener) {
        final WebSocket.Builder builder = this.client.newWebSocketBuilder().connectTimeout(TIMEOUT);
        if (this.token != null) {
            builder.header("Authorization", "Bearer " + this.token);
        }
        if (subprotocol != null) {
            builder.subprotocols(subprotocol);
        }
        headers.forEach(builder::header);
        return builder.buildAsync(URI.create(this.base.replace("http://", "ws://") + path), listener);
    }

    /**
     * Sends a request and returns the body as bytes, for downloads.
     *
     * @param method the HTTP method
     * @param path   the absolute path
     * @param body   the JSON body, or {@code null} for none
     * @return the download
     */
    @NotNull
    public Download download(@NotNull final String method, @NotNull final String path, @Nullable final String body) {
        return this.download(method, path, body, "application/zip, application/problem+json");
    }

    /**
     * Sends a request that accepts the given media types and returns the body as bytes, for downloads of any type.
     *
     * @param method the HTTP method
     * @param path   the absolute path
     * @param body   the JSON body, or {@code null} for none
     * @param accept the Accept header
     * @return the download
     */
    @NotNull
    public Download download(@NotNull final String method,
                             @NotNull final String path,
                             @Nullable final String body,
                             @NotNull final String accept) {
        final HttpRequest.Builder request = this.request(method, path, accept);
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        final HttpResponse<byte[]> response = this.exchange(request, HttpResponse.BodyHandlers.ofByteArray());
        return new Download(response.statusCode(), response.headers().firstValue("Content-Type").orElse(""),
                response.headers().firstValue("Content-Disposition").orElse(""),
                ByteBuffer.wrap(response.body()).asReadOnlyBuffer());
    }

    /**
     * Uploads bytes and returns the JSON answer.
     *
     * @param path        the absolute path
     * @param contentType the content type of the bytes
     * @param bytes       the body
     * @return the answer
     */
    @NotNull
    public Answer upload(@NotNull final String path, @NotNull final String contentType, @NotNull final byte[] bytes) {
        final HttpRequest.Builder request = this.request("POST", path, "application/json, application/problem+json")
                .header("Content-Type", contentType).POST(HttpRequest.BodyPublishers.ofByteArray(bytes));
        final HttpResponse<String> response = this.exchange(request, HttpResponse.BodyHandlers.ofString());
        return new Answer(response.statusCode(), response.headers().firstValue("Content-Type").orElse(""),
                response.headers().firstValue("Location").orElse(""), response.body());
    }

    /**
     * Starts a request with the authentication headers of this client.
     *
     * @param method the HTTP method
     * @param path   the absolute path
     * @param accept the Accept header
     * @return the request builder
     */
    @NotNull
    private HttpRequest.Builder request(@NotNull final String method, @NotNull final String path,
                                        @NotNull final String accept) {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.base + path))
                .timeout(this.timeoutFor(path)).header("Accept", accept);
        if (this.token != null) {
            request.header("Authorization", "Bearer " + this.token);
        } else if (this.sendCsrf && !method.equals("GET")) {
            final String csrf = this.cookie("XSRF-TOKEN");
            if (csrf != null) {
                request.header("X-XSRF-TOKEN", csrf);
            }
        }
        return request;
    }

    /**
     * Sends a request, bounded in time.
     *
     * @param <T>     the body type
     * @param request the request
     * @param handler reads the body
     * @return the response
     */
    @NotNull
    private <T> HttpResponse<T> exchange(@NotNull final HttpRequest.Builder request,
                                         @NotNull final HttpResponse.BodyHandler<T> handler) {
        try {
            return this.client.send(request.build(), handler);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the server", exception);
        }
    }

    /**
     * A downloaded body.
     *
     * @param status             the HTTP status
     * @param contentType        the content type
     * @param contentDisposition the Content-Disposition header, empty if there is none
     * @param bytes              the body bytes, as a read-only buffer so the record compares by content
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Download(int status, @NotNull String contentType, @NotNull String contentDisposition,
                           @NotNull ByteBuffer bytes) {

        /**
         * Returns a copy of the body bytes.
         *
         * @return the bytes
         */
        @NotNull
        public byte[] body() {
            final byte[] copy = new byte[this.bytes.remaining()];
            this.bytes.duplicate().get(copy);
            return copy;
        }
    }

    /**
     * Returns the value of a cookie of this browser.
     *
     * @param name the cookie name
     * @return the value, or {@code null} if the browser has no such cookie
     */
    @Nullable
    public String cookie(@NotNull final String name) {
        for (final HttpCookie cookie : this.cookies.getCookieStore().getCookies()) {
            if (cookie.getName().equals(name)) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /**
     * Writes a value as JSON text, for request bodies.
     *
     * @param value the value, for example a map
     * @return the JSON text
     */
    @NotNull
    public static String json(@NotNull final Object value) {
        return MAPPER.writeValueAsString(value);
    }

    /**
     * An answer of the server.
     *
     * @param status      the HTTP status
     * @param contentType the content type, empty if there is none
     * @param location    the Location header, empty if there is none
     * @param body        the body text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Answer(int status, @NotNull String contentType, @NotNull String location, @NotNull String body) {

        /**
         * Parses the body as JSON.
         *
         * @return the tree
         */
        @NotNull
        public JsonNode tree() {
            return MAPPER.readTree(this.body);
        }

        /**
         * Returns the {@code detail} of a problem document.
         *
         * @return the detail text
         */
        @NotNull
        public String detail() {
            return Objects.requireNonNull(this.tree().get("detail"), "detail of " + this.body).stringValue();
        }
    }

    /**
     * Returns the bound of a request.
     *
     * @param path the request's path
     * @return {@link #API_DOCS_TIMEOUT} for the OpenAPI document, {@link #TIMEOUT} or what {@link #allowing} set for
     *         everything else
     */
    @NotNull
    private Duration timeoutFor(@NotNull final String path) {
        return path.startsWith("/v3/api-docs") ? API_DOCS_TIMEOUT : this.timeout;
    }
}
