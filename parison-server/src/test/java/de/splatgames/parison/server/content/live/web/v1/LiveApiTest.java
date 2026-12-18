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

package de.splatgames.parison.server.content.live.web.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks the live channel over a real server and real WebSockets: who may open it, subscribing with folder access,
 * presence between two people, and operations in order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"parison.live.sweep-interval=50ms", "parison.live.access-recheck=200ms"})
@ActiveProfiles("test")
final class LiveApiTest {

    /**
     * How long a test waits for any one message, handshake or close.
     */
    private static final long WAIT_SECONDS = Patience.seconds(10);


    /**
     * Reads the messages.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * An editor whom the secret folder does not name.
     */
    private HttpTestClient lina;

    /**
     * The project id.
     */
    private String projectId;

    /**
     * A document everyone sees.
     */
    private String notes;

    /**
     * A document in a folder only the owner sees.
     */
    private String plan;

    /**
     * The folder only the owner sees.
     */
    private String secretFolder;

    @BeforeEach
    void createProject() {
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "olga" + run);
        this.lina = admin.createUser(this.port, "lina" + run);
        final String project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Live"))).location();
        this.projectId = project.substring(project.lastIndexOf('/') + 1);
        this.owner.send("PUT", project + "/modules/core.translation", null);
        assertThat(this.owner.send("PUT", project + "/members/lina" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        final HttpTestClient.Answer folder = this.owner.send("POST", project + "/folders", HttpTestClient.json(
                Map.of("name", "Secret")));
        assertThat(folder.status()).as(folder.body()).isEqualTo(201);
        final String folderId = folder.tree().get("id").stringValue();
        final String access = project + "/folders/" + folderId + "/access";
        final long version = this.owner.send("GET", access, null).tree().get("folder").get("version").longValue();
        assertThat(this.owner.send("PUT", access, HttpTestClient.json(Map.of("view", Map.of("restricted", true,
                "people", List.of("olga" + run)), "version", version))).status()).isEqualTo(200);
        this.notes = this.document(project, null, "Notes");
        this.plan = this.document(project, folderId, "Plan");
        this.secretFolder = folderId;
    }

    @Test
    @DisplayName("the handshake is refused without a session, with an API token, another origin or no CSRF token")
    void refusesForeignHandshakes() throws Exception {
        assertThat(this.handshakeStatus(new HttpTestClient(this.port), this.origin(), true, LiveProtocolName.NAME))
                .isEqualTo(401);
        final String token = this.lina.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().get("text").stringValue();
        assertThat(this.handshakeStatus(HttpTestClient.withToken(this.port, Objects.requireNonNull(token)),
                this.origin(), false, LiveProtocolName.NAME)).isEqualTo(403);
        assertThat(this.handshakeStatus(this.lina, "http://evil.example", true, LiveProtocolName.NAME))
                .isEqualTo(403);
        assertThat(this.handshakeStatus(this.lina, null, true, LiveProtocolName.NAME)).isEqualTo(403);
        assertThat(this.handshakeStatus(this.lina, this.origin(), false, LiveProtocolName.NAME)).isEqualTo(403);
        assertThat(this.handshakeStatus(this.lina, this.origin(), true, null)).isEqualTo(400);
    }

    @Test
    @DisplayName("two people see each other's presence by name, and a turned-off module makes the document read only")
    void sharesPresenceAndOperations() throws Exception {
        final Socket olga = this.open(this.owner);
        final Socket linas = this.open(this.lina);
        final JsonNode first = olga.request(this.sub(this.notes), "subscribed");
        assertThat(first.path("resync").asBoolean()).isFalse();
        linas.request(this.sub(this.notes), "subscribed");

        linas.send("{\"t\":\"presence\",\"doc\":\"" + this.notes + "\",\"module\":\"core.translation\","
                + "\"state\":{\"cursor\":{\"row\":7}}}");
        final JsonNode seen = olga.await(message -> message.path("t").asString().equals("presence")
                && !message.path("peers").isEmpty() && !message.path("peers").get(0).path("states").isEmpty());
        final JsonNode peer = seen.path("peers").get(0);
        assertThat(peer.path("person").path("username").asString()).startsWith("lina");
        assertThat(peer.path("states").path("core.translation").path("cursor").path("row").asInt()).isEqualTo(7);

        olga.send("{\"t\":\"op\",\"doc\":\"" + this.notes + "\",\"id\":\"o1\",\"kind\":\"test.echo\",\"data\":1}");
        assertThat(olga.await(message -> message.path("t").asString().equals("nack")).path("reason").asString())
                .as("no operation kind ships yet").isEqualTo("unknown-kind");

        assertThat(this.owner.send("DELETE", "/api/v1/projects/" + this.projectId + "/modules/core.translation",
                null).status()).isEqualTo(204);
        olga.request(this.sub(this.notes), "subscribed");
        olga.send("{\"t\":\"op\",\"doc\":\"" + this.notes + "\",\"id\":\"o2\",\"kind\":\"test.echo\",\"data\":2}");
        assertThat(olga.await(message -> message.path("t").asString().equals("nack")).path("reason").asString())
                .as("a document whose module is turned off is read only").isEqualTo("read-only");

        linas.socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(WAIT_SECONDS, TimeUnit.SECONDS);
        olga.await(message -> message.path("t").asString().equals("presence") && message.path("peers").isEmpty());
        olga.socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("the admission check tells a signed-in browser from an ended session and from a tool")
    void answersAdmission() {
        assertThat(this.lina.send("GET", "/api/v1/live/admission", null).status()).isEqualTo(204);
        assertThat(new HttpTestClient(this.port).send("GET", "/api/v1/live/admission", null).status())
                .isEqualTo(401);
        final String token = this.lina.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().get("text").stringValue();
        assertThat(HttpTestClient.withToken(this.port, Objects.requireNonNull(token))
                .send("GET", "/api/v1/live/admission", null).status()).isEqualTo(403);
    }

    @Test
    @DisplayName("what a browser sends for one person is refused under another person's session, the live channel too")
    void refusesAnotherPersonsSession() throws Exception {
        final String lina = this.lina.send("GET", "/api/v1/session", null).tree().get("username").stringValue();
        final String project = HttpTestClient.json(Map.of("name", "Of Lina"));
        final Map<String, String> forLina = Map.of("X-Parison-Person", lina);
        for (final String method : List.of("GET", "POST")) {
            final HttpTestClient.Answer refused = this.owner.send(method, "/api/v1/projects",
                    "GET".equals(method) ? null : project, forLina);
            assertThat(refused.status()).as(refused.body()).isEqualTo(401);
            assertThat(refused.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:other-person");
        }
        assertThat(this.owner.send("GET", "/api/v1/projects", null).body()).doesNotContain("Of Lina");
        assertThat(this.owner.send("GET", "/api/v1/live/admission", null, forLina).status()).isEqualTo(401);
        assertThat(this.handshakeStatus(this.owner, this.origin(), true, LiveProtocolName.NAME, lina)).isEqualTo(401);

        assertThat(this.owner.send("GET", "/api/v1/session", null).status()).as("the session stays").isEqualTo(200);
        assertThat(this.lina.send("POST", "/api/v1/projects", project, forLina).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("a document in a hidden folder is refused exactly like one that does not exist")
    void refusesHiddenLikeMissing() throws Exception {
        final Socket olga = this.open(this.owner);
        assertThat(olga.request(this.sub(this.plan), "subscribed").path("doc").asString()).isEqualTo(this.plan);
        final Socket linas = this.open(this.lina);
        final JsonNode hidden = linas.request(this.sub(this.plan), "refused");
        final String missing = UUID.randomUUID().toString();
        final JsonNode absent = linas.request(this.sub(missing), "refused");
        assertThat(hidden.toString().replace(this.plan, "X")).isEqualTo(absent.toString().replace(missing, "X"));
        linas.send("{\"t\":\"watch\",\"project\":\"" + this.projectId + "\"}");
        final JsonNode overview = linas.await(message -> message.path("t").asString().equals("overview"));
        assertThat(overview.toString()).doesNotContain(this.plan);
        olga.socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(WAIT_SECONDS, TimeUnit.SECONDS);
        linas.socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("a file's tab shares presence, takes no operations, and a hidden file is refused like a missing one")
    void sharesPresenceOnFiles() throws Exception {
        final String project = "/api/v1/projects/" + this.projectId;
        final String sheet = this.file(project, null, "sheet.txt");
        final String secret = this.file(project, this.secretFolder, "secret.txt");
        final Socket olga = this.open(this.owner);
        final Socket linas = this.open(this.lina);
        olga.request(this.sub(sheet), "subscribed");
        linas.request(this.sub(sheet), "subscribed");
        // Joining is presence enough: the owner sees Lina on the file without any state of a module.
        final JsonNode seen = olga.await(message -> message.path("t").asString().equals("presence")
                && !message.path("peers").isEmpty());
        assertThat(seen.path("peers").get(0).path("person").path("username").asString()).startsWith("lina");

        olga.send("{\"t\":\"op\",\"doc\":\"" + sheet + "\",\"id\":\"o1\",\"kind\":\"test.echo\",\"data\":1}");
        assertThat(olga.await(message -> message.path("t").asString().equals("nack")).path("reason").asString())
                .as("a file takes no operations").isEqualTo("read-only");

        final JsonNode hidden = linas.request(this.sub(secret), "refused");
        final String missing = UUID.randomUUID().toString();
        final JsonNode absent = linas.request(this.sub(missing), "refused");
        assertThat(hidden.toString().replace(secret, "X")).isEqualTo(absent.toString().replace(missing, "X"));
        olga.socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(WAIT_SECONDS, TimeUnit.SECONDS);
        linas.socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("a file moved into a folder the person cannot see ends their subscription at the next access check")
    void revokesPresenceOnFilesMovedOutOfSight() throws Exception {
        final String project = "/api/v1/projects/" + this.projectId;
        final String sheet = this.file(project, null, "moving.txt");
        final Socket linas = this.open(this.lina);
        linas.request(this.sub(sheet), "subscribed");
        // A file just uploaded has version 0.
        final HttpTestClient.Answer moved = this.owner.send("PATCH", project + "/assets/" + sheet,
                HttpTestClient.json(Map.of("folder", this.secretFolder, "version", 0)));
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);

        // This server checks access again every 200 ms; the subscription ends with the same refusal as a missing file.
        final JsonNode refused = linas.await(message -> message.path("t").asString().equals("refused")
                && message.path("doc").asString().equals(sheet));
        assertThat(refused.path("reason").asString()).isEqualTo("not-found");
        assertThat(linas.request(this.sub(sheet), "refused").path("reason").asString()).isEqualTo("not-found");
        linas.socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * Uploads a plain file.
     *
     * @param project the project path
     * @param folder  the folder id, or {@code null} for the top
     * @param name    the file's name
     * @return the file id
     */
    @NotNull
    private String file(@NotNull final String project, @Nullable final String folder, @NotNull final String name) {
        final String boundary = "live" + UUID.randomUUID().toString().substring(0, 8);
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: text/plain\r\n\r\nnotes\r\n--" + boundary + "--\r\n")
                .getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer added = this.owner.upload(project + "/assets" + (folder == null ? ""
                : "?folder=" + folder), "multipart/form-data; boundary=" + boundary, body.toByteArray());
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        return added.tree().get("id").stringValue();
    }

    /**
     * Creates a translation table.
     *
     * @param project the project path
     * @param folder  the folder id, or {@code null} for the top
     * @param name    the name
     * @return the document id
     */
    @NotNull
    private String document(@NotNull final String project, @Nullable final String folder, @NotNull final String name) {
        final Map<String, Object> body = new HashMap<>(Map.of("module", "core.translation", "type",
                "table", "name", name));
        if (folder != null) {
            body.put("folder", folder);
        }
        final HttpTestClient.Answer created = this.owner.send("POST", project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location().substring(created.location().lastIndexOf('/') + 1);
    }

    /**
     * Returns the server's own origin.
     *
     * @return the origin
     */
    @NotNull
    private String origin() {
        return "http://localhost:" + this.port;
    }

    /**
     * Writes a {@code sub} message for a document of the project.
     *
     * @param documentId the document
     * @return the message
     */
    @NotNull
    private String sub(@NotNull final String documentId) {
        return "{\"t\":\"sub\",\"project\":\"" + this.projectId + "\",\"doc\":\"" + documentId + "\"}";
    }

    /**
     * Opens the live channel as a browser on the server's page and waits for the welcome.
     *
     * @param browser the browser
     * @return the socket
     * @throws Exception if the handshake fails or no welcome arrives in time
     */
    @NotNull
    private Socket open(@NotNull final HttpTestClient browser) throws Exception {
        final Listener listener = new Listener();
        final WebSocket socket = browser.webSocket("/api/v1/live?csrf=" + browser.cookie("XSRF-TOKEN"),
                LiveProtocolName.NAME, Map.of("Origin", this.origin()), listener).get(WAIT_SECONDS, TimeUnit.SECONDS);
        final Socket opened = new Socket(socket, listener);
        assertThat(opened.next().path("t").asString()).isEqualTo("welcome");
        return opened;
    }

    /**
     * Tries a handshake and returns the status it was refused with.
     *
     * @param browser     the browser or tool
     * @param origin      the {@code Origin} header, or {@code null} for none
     * @param csrf        whether to send the CSRF token
     * @param subprotocol the subprotocol to ask for, or {@code null}
     * @return the HTTP status of the refusal
     * @throws Exception if the handshake does not end in time
     */
    private int handshakeStatus(@NotNull final HttpTestClient browser,
                                @Nullable final String origin,
                                final boolean csrf,
                                @Nullable final String subprotocol) throws Exception {
        return this.handshakeStatus(browser, origin, csrf, subprotocol, null);
    }

    /**
     * Tries a handshake that names the person it is made for, and returns the status it was refused with.
     *
     * @param browser     the browser or tool
     * @param origin      the {@code Origin} header, or {@code null} for none
     * @param csrf        whether to send the CSRF token
     * @param subprotocol the subprotocol to ask for, or {@code null}
     * @param person      the person to name, or {@code null} for nobody
     * @return the HTTP status of the refusal
     * @throws Exception if the handshake does not end in time
     */
    private int handshakeStatus(@NotNull final HttpTestClient browser,
                                @Nullable final String origin,
                                final boolean csrf,
                                @Nullable final String subprotocol,
                                @Nullable final String person) throws Exception {
        final String token = browser.cookie("XSRF-TOKEN");
        final String path = "/api/v1/live" + (csrf && token != null ? "?csrf=" + token : "")
                + (person == null ? "" : "&person=" + person);
        try {
            final WebSocket socket = browser.webSocket(path, subprotocol,
                    origin == null ? Map.of() : Map.of("Origin", origin), new Listener())
                    .get(WAIT_SECONDS, TimeUnit.SECONDS);
            socket.abort();
            return fail("The handshake was accepted");
        } catch (final ExecutionException exception) {
            if (exception.getCause() instanceof final WebSocketHandshakeException refused) {
                return refused.getResponse().statusCode();
            }
            throw exception;
        }
    }

    /**
     * The protocol's subprotocol name, written out so the test checks the contract rather than the constant.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LiveProtocolName {

        /**
         * The name.
         */
        @NotNull
        static final String NAME = "parison.live.1";

        /**
         * Prevents instantiation.
         */
        private LiveProtocolName() {
        }
    }

    /**
     * Collects the text messages of a socket.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Listener implements WebSocket.Listener {

        /**
         * The complete messages, in order.
         */
        @NotNull
        private final LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();

        /**
         * The parts of a message that arrived in several frames.
         */
        @NotNull
        private final StringBuilder partial = new StringBuilder();

        /**
         * The close code once the socket closed.
         */
        @NotNull
        private final CompletableFuture<Integer> closed = new CompletableFuture<>();

        /**
         * Collects a text frame.
         *
         * @param socket the socket
         * @param data   the text
         * @param last   whether it ends the message
         * @return {@code null}, done at once
         */
        @Nullable
        @Override
        public CompletionStage<?> onText(@NotNull final WebSocket socket,
                                         @NotNull final CharSequence data,
                                         final boolean last) {
            this.partial.append(data);
            if (last) {
                this.messages.add(this.partial.toString());
                this.partial.setLength(0);
            }
            socket.request(1);
            return null;
        }

        /**
         * Records the close.
         *
         * @param socket     the socket
         * @param statusCode the close code
         * @param reason     the reason
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompletionStage<?> onClose(@NotNull final WebSocket socket,
                                          final int statusCode,
                                          @NotNull final String reason) {
            this.closed.complete(statusCode);
            return null;
        }

        /**
         * Records a failure as a close without a code.
         *
         * @param socket the socket
         * @param error  the failure
         */
        @Override
        public void onError(@NotNull final WebSocket socket, @NotNull final Throwable error) {
            this.closed.complete(-1);
        }
    }

    /**
     * An open socket with its messages.
     *
     * @param socket   the socket
     * @param listener its messages
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Socket(@NotNull WebSocket socket, @NotNull Listener listener) {

        /**
         * Sends a text message.
         *
         * @param text the message
         * @throws Exception if it cannot be sent in time
         */
        void send(@NotNull final String text) throws Exception {
            this.socket.sendText(text, true).get(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        /**
         * Returns the next message.
         *
         * @return the message
         * @throws Exception if none arrives in time
         */
        @NotNull
        JsonNode next() throws Exception {
            final String text = this.listener.messages.poll(WAIT_SECONDS, TimeUnit.SECONDS);
            if (text == null) {
                throw new TimeoutException("No message within " + WAIT_SECONDS + " s");
            }
            return MAPPER.readTree(text);
        }

        /**
         * Skips messages until one matches.
         *
         * @param wanted what the message must satisfy
         * @return the message
         * @throws Exception if none arrives in time
         */
        @NotNull
        JsonNode await(@NotNull final Predicate<JsonNode> wanted) throws Exception {
            return this.await(wanted, WAIT_SECONDS);
        }

        /**
         * Waits for a message that matches, for a given time.
         *
         * @param wanted  what the message must satisfy
         * @param seconds how long to wait
         * @return the message
         * @throws Exception if none arrives in time
         */
        @NotNull
        JsonNode await(@NotNull final Predicate<JsonNode> wanted, final long seconds) throws Exception {
            final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
            while (System.nanoTime() < end) {
                final String text = this.listener.messages.poll(Math.max(1, end - System.nanoTime()),
                        TimeUnit.NANOSECONDS);
                if (text == null) {
                    break;
                }
                final JsonNode message = MAPPER.readTree(text);
                if (wanted.test(message)) {
                    return message;
                }
            }
            throw new TimeoutException("No matching message within " + seconds + " s");
        }

        /**
         * Sends a message and waits for the answer of a type.
         *
         * @param text the message
         * @param type the type of the answer
         * @return the answer
         * @throws Exception if none arrives in time
         */
        @NotNull
        JsonNode request(@NotNull final String text, @NotNull final String type) throws Exception {
            this.send(text);
            return this.await(message -> message.path("t").asString().equals(type));
        }
    }
}
