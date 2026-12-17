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

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.Serial;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The agents' endpoint {@code /mcp}: checks who calls, decides the protocol generation, and hands the request to
 * that generation's adapter.
 *
 * <h2>Who reaches it</h2>
 * The endpoint sits behind the security chain of {@code /mcp}, which accepts only Parison's own agent tokens and
 * connection keys. It checks once more that the request acts as an agent and answers {@code 401} otherwise, so a
 * browser session or a personal API token that somehow passed another chain never reaches a tool. The agent it
 * checked is the only one the adapters act as ({@link McpRequest}).
 *
 * <h2>What it does</h2>
 * <ul>
 *   <li>A request made with an access token records the connection's use, so a connection used only through
 *       tokens never expires as unused; a request made with a connection key does not, because checking the key
 *       already recorded the use.</li>
 *   <li>A request whose {@code Origin} header names another site than the server's own is answered {@code 403}
 *       ({@link McpGuards#origins()}): a page in a browser, even one that rebound a name to this server, never
 *       reaches a tool. Agent clients send no {@code Origin} and are not asked.</li>
 *   <li>{@code GET} and {@code DELETE} are answered {@code 405}: both generations are served without sessions and
 *       without server-sent streams of their own.</li>
 *   <li>A {@code POST} body larger than the limit is answered {@code 413} before it is read to the end.</li>
 *   <li>{@code notifications/cancelled} cancels the named call of the same connection, if it still runs, and is
 *       answered {@code 202}.</li>
 *   <li>Every request that does work takes one call of the connection's per-minute budget, once
 *       ({@link McpGuards#budget()}): listing, reading resources, rendering prompts and completing count as calls
 *       do. The handshake ({@code initialize}, {@code server/discover}) and {@code ping} do no work and take
 *       nothing; {@code tools/call} takes its call where it runs, so that a refused call is a tool result the agent
 *       reads. A request over the budget is answered with a JSON-RPC error and recorded in the call log as
 *       {@code limited}; it reaches no adapter.</li>
 *   <li>Every request that does work is in the connection's call log: tool calls, resource reads and prompt
 *       renderings are recorded where they run, with what they named and in which project; every other one, lists
 *       and completions above all, is recorded here.</li>
 *   <li>Every other request goes to the adapter of its {@link Generation}. A {@code tools/call} is registered in
 *       {@link InFlightCalls} while it runs, and the response is watched for a failed write, which is how a closed
 *       stream shows ({@link RequestCancellation}).</li>
 * </ul>
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class McpEndpoint extends HttpServlet {

    /**
     * The most bytes of one request body.
     */
    public static final int MAX_BODY = 4 * 1024 * 1024;

    /**
     * Serializable as every servlet; never serialized.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Logs refused requests.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(McpEndpoint.class);

    /**
     * The JSON-RPC error code of a request the connection's budget refused, in the range the specification leaves to
     * servers.
     */
    public static final int LIMITED = -32029;

    /**
     * The seconds after which a refused request may be tried again: the budget counts calls of the last minute.
     */
    private static final int RETRY_AFTER = 60;

    /**
     * The most characters of a name the call log keeps.
     */
    private static final int NAME_LIMIT = 200;

    /**
     * The methods that do no work and take nothing of the budget.
     */
    @NotNull
    private static final Set<String> FREE = Set.of("initialize", "server/discover", "ping");

    /**
     * The methods recorded in the call log where they run, with the budget taken there ({@code tools/call}) or here.
     */
    @NotNull
    private static final Set<String> RECORDED_LATER = Set.of("tools/call", "resources/read", "prompts/get");

    /**
     * Finds the agent a request acts as.
     */
    @NotNull
    private final transient Supplier<Optional<Actor>> agents;

    /**
     * Records that a connection made a call.
     */
    @NotNull
    private final transient Consumer<UUID> uses;

    /**
     * The modern generation's adapter.
     */
    @NotNull
    private final transient HttpServlet modern;

    /**
     * The legacy generation's adapter.
     */
    @NotNull
    private final transient HttpServlet legacy;

    /**
     * The calls running now.
     */
    @NotNull
    private final transient InFlightCalls running;

    /**
     * Reads the envelope of a request.
     */
    @NotNull
    private final transient JsonMapper json;

    /**
     * The checks of origin and budget and the call log.
     */
    @NotNull
    private final transient McpGuards guards;

    /**
     * Creates the endpoint.
     *
     * @param agents  finds the agent a request acts as; empty for anyone but an agent
     * @param uses    records that a connection made a call with an access token
     * @param modern  the modern generation's adapter
     * @param legacy  the legacy generation's adapter
     * @param running the calls running now
     * @param json    reads the envelope of a request
     * @param guards  the checks of origin and budget and the call log
     * @throws NullPointerException if an argument is {@code null}
     */
    public McpEndpoint(@NotNull final Supplier<Optional<Actor>> agents,
                       @NotNull final Consumer<UUID> uses,
                       @NotNull final HttpServlet modern,
                       @NotNull final HttpServlet legacy,
                       @NotNull final InFlightCalls running,
                       @NotNull final JsonMapper json,
                       @NotNull final McpGuards guards) {
        this.agents = Objects.requireNonNull(agents, "agents");
        this.uses = Objects.requireNonNull(uses, "uses");
        this.modern = Objects.requireNonNull(modern, "modern");
        this.legacy = Objects.requireNonNull(legacy, "legacy");
        this.running = Objects.requireNonNull(running, "running");
        this.json = Objects.requireNonNull(json, "json");
        this.guards = Objects.requireNonNull(guards, "guards");
    }

    /**
     * Answers one request, as the type describes.
     *
     * @param request  the request
     * @param response the response
     * @throws IOException      if the request cannot be read or the response not written
     * @throws ServletException if an adapter fails
     */
    @Override
    protected void service(@NotNull final HttpServletRequest request, @NotNull final HttpServletResponse response)
            throws ServletException, IOException {
        final Optional<Actor> agent = this.agents.get();
        if (agent.isEmpty() || !agent.get().isAgent()) {
            LOG.warn("A request reached /mcp without an agent; refused");
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        if (request.getHeader("Origin") != null && !this.guards.origins().test(request)) {
            LOG.warn("A request reached /mcp from the foreign origin {}; refused", request.getHeader("Origin"));
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        if (!keyed(request)) {
            try {
                this.uses.accept(Objects.requireNonNull(agent.get().agent()).connectionId());
            } catch (final RuntimeException failed) {
                LOG.warn("The use of an agent connection could not be recorded", failed);
            }
        }
        if (!"POST".equals(request.getMethod())) {
            response.setHeader("Allow", "POST");
            response.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
            return;
        }
        if (request.getContentLengthLong() > MAX_BODY) {
            response.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
            return;
        }
        final byte[] body = read(request.getInputStream());
        if (body == null) {
            response.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
            return;
        }
        final Envelope envelope = this.envelope(body);
        final Actor actor = agent.get();
        if (envelope.notification && "notifications/cancelled".equals(envelope.method)) {
            if (envelope.cancelled != null) {
                this.running.cancel(Objects.requireNonNull(actor.agent()).connectionId(), envelope.cancelled);
            }
            response.setStatus(HttpServletResponse.SC_ACCEPTED);
            return;
        }
        final boolean works = envelope.id != null && envelope.method != null && !FREE.contains(envelope.method);
        final boolean recordHere = works && !RECORDED_LATER.contains(envelope.method);
        final Instant started = this.guards.clock().instant();
        if (works && !"tools/call".equals(envelope.method)) {
            final Optional<String> refused = this.guards.budget().apply(Objects.requireNonNull(actor.agent())
                    .connectionId());
            if (refused.isPresent()) {
                this.record(actor, envelope, "limited", started);
                this.refuse(response, Objects.requireNonNull(envelope.id), refused.get());
                return;
            }
        }
        if (!recordHere) {
            this.dispatch(request, response, actor, envelope, body);
            return;
        }
        boolean done = false;
        try {
            this.dispatch(request, response, actor, envelope, body);
            done = true;
        } finally {
            this.record(actor, envelope, done ? "ok" : "failed", started);
        }
    }

    /**
     * Hands a request to the adapter of its generation, registering a tool call while it runs.
     *
     * @param request  the request
     * @param response the response
     * @param actor    the agent
     * @param envelope the parts of the request the endpoint decides by
     * @param body     the body, already read
     * @throws IOException      if the response cannot be written
     * @throws ServletException if the adapter fails
     */
    private void dispatch(@NotNull final HttpServletRequest request,
                          @NotNull final HttpServletResponse response,
                          @NotNull final Actor actor,
                          @NotNull final Envelope envelope,
                          @NotNull final byte @NotNull [] body) throws ServletException, IOException {
        final AtomicBoolean broken = new AtomicBoolean();
        final RequestCancellation cancellation = new RequestCancellation(broken::get);
        final HttpServletRequest replay = new Replay(request, body);
        replay.setAttribute(McpRequest.KEY, new McpRequest(actor, cancellation));
        final HttpServletResponse watched = new Watched(response, broken);
        final HttpServlet adapter = Generation.of(request.getHeader("MCP-Protocol-Version"), envelope.method,
                envelope.metaVersion) == Generation.MODERN ? this.modern : this.legacy;
        if (envelope.id == null || !"tools/call".equals(envelope.method)) {
            adapter.service(replay, watched);
            return;
        }
        final InFlightCalls.Registration registration = this.running.register(
                Objects.requireNonNull(actor.agent()).connectionId(), envelope.id, cancellation);
        try {
            adapter.service(replay, watched);
        } finally {
            registration.close();
        }
    }

    /**
     * Writes a request into the call log; a failure is logged and never fails the request.
     *
     * @param actor    the agent
     * @param envelope the request
     * @param outcome  what came of it
     * @param started  when it started
     */
    private void record(@NotNull final Actor actor,
                        @NotNull final Envelope envelope,
                        @NotNull final String outcome,
                        @NotNull final Instant started) {
        try {
            this.guards.log().record(actor, Objects.requireNonNull(envelope.method), envelope.name, outcome,
                    started);
        } catch (final RuntimeException failed) {
            LOG.warn("An agent's {} could not be logged", envelope.method, failed);
        }
    }

    /**
     * Answers a request the budget refused with a JSON-RPC error that says why and when to try again.
     *
     * @param response the response
     * @param id       the request's id as JSON text
     * @param reason   the sentence the agent reads
     * @throws IOException if the response cannot be written
     */
    private void refuse(@NotNull final HttpServletResponse response,
                        @NotNull final String id,
                        @NotNull final String reason) throws IOException {
        final ObjectNode answer = this.json.createObjectNode();
        answer.put("jsonrpc", "2.0");
        answer.set("id", this.json.readTree(id));
        final ObjectNode error = answer.putObject("error");
        error.put("code", LIMITED);
        error.put("message", reason);
        error.putObject("data").put("retryAfterSeconds", RETRY_AFTER);
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(this.json.writeValueAsString(answer));
    }

    /**
     * Reads the parts of the envelope the endpoint decides by; tolerant of anything malformed, which the adapter
     * then answers.
     *
     * @param body the body
     * @return the envelope
     */
    @NotNull
    private Envelope envelope(@NotNull final byte @NotNull [] body) {
        final JsonNode message;
        try {
            message = this.json.readTree(body);
        } catch (final RuntimeException malformed) {
            return new Envelope(null, null, null, false, null, "");
        }
        if (message == null || !message.isObject() || !message.path("method").isString()) {
            return new Envelope(null, null, null, false, null, "");
        }
        final JsonNode id = message.get("id");
        final JsonNode params = message.path("params");
        final JsonNode version = params.path("_meta").path("io.modelcontextprotocol/protocolVersion");
        final JsonNode cancelled = params.get("requestId");
        return new Envelope(message.get("method").asString(), id == null || id.isNull() ? null : id.toString(),
                version.isString() ? version.asString() : null, id == null,
                cancelled == null || cancelled.isNull() ? null : cancelled.toString(), named(params));
    }

    /**
     * Returns what a request names, for the call log: a resource's address, a prompt's or tool's name, or the
     * reference a completion completes for.
     *
     * @param params the request's parameters
     * @return the name, at most 200 characters, or the empty string
     */
    @NotNull
    private static String named(@NotNull final JsonNode params) {
        for (final JsonNode candidate : new JsonNode[] {params.path("name"), params.path("uri"),
                params.path("ref").path("name"), params.path("ref").path("uri")}) {
            if (candidate.isString()) {
                final String text = candidate.asString();
                return text.length() > NAME_LIMIT ? text.substring(0, NAME_LIMIT) : text;
            }
        }
        return "";
    }

    /**
     * Tells whether a request was made with a connection key rather than an access token.
     *
     * @param request the request
     * @return {@code true} if its bearer credential is a connection key
     */
    static boolean keyed(@NotNull final HttpServletRequest request) {
        final String header = request.getHeader("Authorization");
        return header != null && header.regionMatches(true, 0, "Bearer ", 0, "Bearer ".length())
                && header.substring("Bearer ".length()).strip().startsWith(AgentEndpoints.KEY_PREFIX);
    }

    /**
     * Reads a body up to the limit.
     *
     * @param in the body
     * @return the bytes, or {@code null} if the body is larger than {@value #MAX_BODY} bytes
     * @throws IOException if the body cannot be read
     */
    private static byte @Nullable [] read(@NotNull final InputStream in) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > MAX_BODY) {
                return null;
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    /**
     * The parts of a JSON-RPC message the endpoint decides by.
     *
     * @param method       the method, or {@code null} if the body is not a JSON-RPC message
     * @param id           the request id as JSON text, or {@code null} for a notification
     * @param metaVersion  the version in {@code params._meta}, or {@code null}
     * @param notification whether the message is a notification
     * @param cancelled    the request id a cancellation names, as JSON text, or {@code null}
     * @param name         what the request names, for the call log, or the empty string
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Envelope(@Nullable String method,
                            @Nullable String id,
                            @Nullable String metaVersion,
                            boolean notification,
                            @Nullable String cancelled,
                            @NotNull String name) {
    }

    /**
     * A request whose body was already read, replayed from memory to the adapter.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Replay extends HttpServletRequestWrapper {

        /**
         * The body.
         */
        private @NotNull final byte @NotNull [] body;

        /**
         * Wraps a request.
         *
         * @param request the request
         * @param body    its body, already read
         */
        Replay(@NotNull final HttpServletRequest request, @NotNull final byte @NotNull [] body) {
            super(request);
            this.body = body;
        }

        /**
         * Returns the body's length.
         *
         * @return the length in bytes
         */
        @Override
        public int getContentLength() {
            return this.body.length;
        }

        /**
         * Returns the body's length.
         *
         * @return the length in bytes
         */
        @Override
        public long getContentLengthLong() {
            return this.body.length;
        }

        /**
         * Returns the body as a stream.
         *
         * @return a new stream over the body
         */
        @NotNull
        @Override
        public ServletInputStream getInputStream() {
            return new ReplayStream(new ByteArrayInputStream(this.body));
        }

        /**
         * Returns the body as text.
         *
         * @return a new reader over the body, in the request's encoding or UTF-8
         * @throws IOException if the encoding is not supported
         */
        @NotNull
        @Override
        public BufferedReader getReader() throws IOException {
            final String encoding = this.getCharacterEncoding();
            return new BufferedReader(new InputStreamReader(this.getInputStream(), encoding == null
                    ? StandardCharsets.UTF_8 : Charset.forName(encoding)));
        }
    }

    /**
     * A response that remembers whether a write through its writer failed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Watched extends HttpServletResponseWrapper {

        /**
         * Set when a write failed.
         */
        @NotNull
        private final AtomicBoolean broken;

        /**
         * The watching writer, made on first use.
         */
        @Nullable
        private PrintWriter writer;

        /**
         * Wraps a response.
         *
         * @param response the response
         * @param broken   set when a write failed
         */
        Watched(@NotNull final HttpServletResponse response, @NotNull final AtomicBoolean broken) {
            super(response);
            this.broken = broken;
        }

        /**
         * Returns a writer that reports a failed write.
         *
         * @return the writer
         * @throws IOException if the response's writer cannot be had
         */
        @NotNull
        @Override
        public PrintWriter getWriter() throws IOException {
            if (this.writer == null) {
                final PrintWriter inner = super.getWriter();
                this.writer = new WatchingWriter(inner, this.broken);
            }
            return this.writer;
        }
    }

    /**
     * A stream over a body already in memory.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReplayStream extends ServletInputStream {

        /**
         * The body.
         */
        @NotNull
        private final ByteArrayInputStream in;

        /**
         * Creates the stream.
         *
         * @param in the body
         */
        ReplayStream(@NotNull final ByteArrayInputStream in) {
            this.in = in;
        }

        /**
         * Tells whether the body was read to its end.
         *
         * @return {@code true} at the end
         */
        @Override
        public boolean isFinished() {
            return this.in.available() == 0;
        }

        /**
         * Tells that the body can be read without blocking, which it always can.
         *
         * @return {@code true}
         */
        @Override
        public boolean isReady() {
            return true;
        }

        /**
         * Refuses non-blocking reading, which the adapters never use.
         *
         * @param listener the listener
         * @throws IllegalStateException always
         */
        @Override
        public void setReadListener(@NotNull final ReadListener listener) {
            throw new IllegalStateException("The body is replayed from memory and read blocking");
        }

        /**
         * Reads one byte.
         *
         * @return the byte, or -1 at the end
         */
        @Override
        public int read() {
            return this.in.read();
        }

        /**
         * Reads bytes.
         *
         * @param bytes  where to put them
         * @param offset where to start
         * @param length the most to read
         * @return how many were read, or -1 at the end
         */
        @Override
        public int read(@NotNull final byte @NotNull [] bytes, final int offset, final int length) {
            return this.in.read(bytes, offset, length);
        }
    }

    /**
     * A writer that reports a failed write of the writer it wraps; the servlet container's writer swallows the
     * failure and only tells it to {@link PrintWriter#checkError()}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class WatchingWriter extends PrintWriter {

        /**
         * The container's writer.
         */
        @NotNull
        private final PrintWriter inner;

        /**
         * Set when a write failed.
         */
        @NotNull
        private final AtomicBoolean broken;

        /**
         * Wraps a writer.
         *
         * @param inner  the container's writer
         * @param broken set when a write failed
         */
        WatchingWriter(@NotNull final PrintWriter inner, @NotNull final AtomicBoolean broken) {
            super(inner);
            this.inner = inner;
            this.broken = broken;
        }

        /**
         * Flushes and tells whether any write failed, remembering a failure.
         *
         * @return {@code true} if a write failed
         */
        @Override
        public boolean checkError() {
            final boolean failed = super.checkError() || this.inner.checkError();
            if (failed) {
                this.broken.set(true);
            }
            return failed;
        }
    }
}
