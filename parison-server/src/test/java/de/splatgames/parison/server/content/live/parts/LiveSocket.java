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

package de.splatgames.parison.server.content.live.parts;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A browser's live channel in the tests: a real WebSocket with its messages, and helpers to subscribe and to send an
 * operation and wait for its answer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveSocket implements AutoCloseable {

    /**
     * How long a test waits for any one message, handshake or close.
     */
    static final long WAIT_SECONDS = Patience.seconds(10);

    /**
     * Reads the messages.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Numbers the operations of all sockets, for their ids.
     */
    @NotNull
    private static final AtomicInteger OPS = new AtomicInteger();

    /**
     * The socket.
     */
    @NotNull
    private final WebSocket socket;

    /**
     * Its messages.
     */
    @NotNull
    private final Listener listener;

    /**
     * Creates the wrapper.
     *
     * @param socket   the socket
     * @param listener its messages
     */
    private LiveSocket(@NotNull final WebSocket socket, @NotNull final Listener listener) {
        this.socket = socket;
        this.listener = listener;
    }

    /**
     * Opens the live channel as a browser on the server's page and waits for the welcome.
     *
     * @param browser the signed-in browser
     * @param port    the server's port
     * @return the socket
     * @throws Exception if the handshake fails or no welcome arrives in time
     */
    @NotNull
    public static LiveSocket open(@NotNull final HttpTestClient browser, final int port) throws Exception {
        final Listener listener = new Listener();
        final WebSocket socket = browser.webSocket("/api/v1/live?csrf=" + browser.cookie("XSRF-TOKEN"),
                "parison.live.1", Map.of("Origin", "http://localhost:" + port), listener)
                .get(WAIT_SECONDS, TimeUnit.SECONDS);
        final LiveSocket opened = new LiveSocket(socket, listener);
        if (!opened.next().path("t").asString().equals("welcome")) {
            throw new AssertionError("The first message is not the welcome");
        }
        return opened;
    }

    /**
     * Subscribes to a document and returns the answer: {@code subscribed} or {@code refused}.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param since      the last sequence number seen, or {@code null}
     * @param epoch      the epoch it belongs to, or {@code null}
     * @return the answer
     * @throws Exception if none arrives in time
     */
    @NotNull
    JsonNode subscribe(@NotNull final String projectId,
                       @NotNull final String documentId,
                       @Nullable final Long since,
                       @Nullable final String epoch) throws Exception {
        this.send("{\"t\":\"sub\",\"project\":\"" + projectId + "\",\"doc\":\"" + documentId + "\""
                + (since == null ? "" : ",\"since\":" + since) + (epoch == null ? "" : ",\"epoch\":\"" + epoch + "\"")
                + "}");
        return this.await(message -> (message.path("t").asString().equals("subscribed")
                || message.path("t").asString().equals("refused")) && message.path("doc").asString()
                .equals(documentId));
    }

    /**
     * Sends an operation and waits for its answer.
     *
     * @param documentId the document
     * @param kind       the operation's kind
     * @param data       the payload as JSON text
     * @return the {@code ack} or {@code nack}
     * @throws Exception if none arrives in time
     */
    @NotNull
    JsonNode op(@NotNull final String documentId, @NotNull final String kind, @NotNull final String data)
            throws Exception {
        return this.op(documentId, "op" + OPS.incrementAndGet(), kind, data);
    }

    /**
     * Sends an operation under an id of the caller's, as a client that repeats one does, and waits for its answer.
     *
     * @param documentId the document
     * @param id         the operation's id
     * @param kind       the operation's kind
     * @param data       the payload as JSON text
     * @return the {@code ack} or {@code nack}
     * @throws Exception if none arrives in time
     */
    @NotNull
    JsonNode op(@NotNull final String documentId,
                @NotNull final String id,
                @NotNull final String kind,
                @NotNull final String data) throws Exception {
        this.send("{\"t\":\"op\",\"doc\":\"" + documentId + "\",\"id\":\"" + id + "\",\"kind\":\"" + kind
                + "\",\"data\":" + data + "}");
        return this.await(message -> (message.path("t").asString().equals("ack")
                || message.path("t").asString().equals("nack")) && message.path("id").asString().equals(id));
    }

    /**
     * Waits for the next operation of others on a document.
     *
     * @param documentId the document
     * @return the {@code op} message
     * @throws Exception if none arrives in time
     */
    @NotNull
    JsonNode nextOp(@NotNull final String documentId) throws Exception {
        return this.await(message -> message.path("t").asString().equals("op")
                && message.path("doc").asString().equals(documentId));
    }

    /**
     * Collects every message up to and including the first that matches.
     *
     * @param wanted what the last message must satisfy
     * @return the messages, the matching one last
     * @throws Exception if none matches in time
     */
    @NotNull
    List<JsonNode> collect(@NotNull final Predicate<JsonNode> wanted) throws Exception {
        final List<JsonNode> seen = new ArrayList<>();
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (System.nanoTime() < end) {
            final JsonNode message = this.next();
            seen.add(message);
            if (wanted.test(message)) {
                return seen;
            }
        }
        throw new TimeoutException("No matching message within " + WAIT_SECONDS + " s");
    }

    /**
     * Sends a text message.
     *
     * @param text the message
     * @throws Exception if it cannot be sent in time
     */
    public void send(@NotNull final String text) throws Exception {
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
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (System.nanoTime() < end) {
            final JsonNode message = this.next();
            if (wanted.test(message)) {
                return message;
            }
        }
        throw new TimeoutException("No matching message within " + WAIT_SECONDS + " s");
    }

    /**
     * Waits until the socket closed, as after the server stopped.
     *
     * @return the close code, or -1 for a failure
     * @throws Exception if it does not close in time
     */
    public int awaitClose() throws Exception {
        return this.listener.closed.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * Closes the socket, waiting a bounded time for the close to be sent. Does nothing if the server ended the
     * connection already: the client answers that close by itself, and a second one would fail if it came later.
     *
     * @throws ExecutionException if sending the close fails
     * @throws TimeoutException   if the close cannot be sent in time
     */
    @Override
    public void close() throws ExecutionException, TimeoutException {
        if (this.listener.closed.isDone() || this.socket.isOutputClosed()) {
            return;
        }
        try {
            this.socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while closing the socket", interrupted);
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
}
