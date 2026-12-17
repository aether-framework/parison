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

import de.splatgames.parison.server.content.live.service.LiveConnection;
import de.splatgames.parison.server.content.live.service.LiveHub;
import de.splatgames.parison.server.content.live.service.LiveProtocol;
import de.splatgames.parison.server.content.live.service.LiveTransport;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import jakarta.websocket.CloseReason;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.MessageHandler;
import jakarta.websocket.Session;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The WebSocket endpoint of one live connection: it hands the socket's text messages to the hub and the hub's
 * messages to the socket.
 *
 * <p>The person and the HTTP session come from the handshake, which {@link LiveController} checked; the endpoint
 * itself trusts them. The container closes a text message over the hub's size limit with 1009; a binary message is
 * not part of the protocol and closes the socket with {@link LiveProtocol#BAD_MESSAGE}.
 *
 * <p>The container calls the endpoint for one socket on one thread at a time; the transport may be called from any
 * thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveSocket extends Endpoint {

    /**
     * Where socket failures are reported.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(LiveSocket.class);

    /**
     * The hub.
     */
    @NotNull
    private final LiveHub hub;

    /**
     * The person the handshake belonged to.
     */
    @NotNull
    private final LivePerson person;

    /**
     * The HTTP session of the handshake.
     */
    @NotNull
    private final String sessionId;

    /**
     * The hub's connection, or {@code null} before the socket opened or when the hub refused it.
     */
    @Nullable
    private volatile LiveConnection connection;

    /**
     * Creates the endpoint of one socket.
     *
     * @param hub       the hub
     * @param person    the person of the handshake
     * @param sessionId the HTTP session of the handshake
     * @throws NullPointerException if an argument is {@code null}
     */
    LiveSocket(@NotNull final LiveHub hub, @NotNull final LivePerson person, @NotNull final String sessionId) {
        this.hub = Objects.requireNonNull(hub, "hub");
        this.person = Objects.requireNonNull(person, "person");
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
    }

    /**
     * Opens the hub's connection for the socket and starts handing it the socket's messages.
     *
     * @param session the socket
     * @param config  the endpoint's configuration
     */
    @Override
    public void onOpen(@NotNull final Session session, @NotNull final EndpointConfig config) {
        session.setMaxTextMessageBufferSize(this.hub.limits().messageBytes());
        session.setMaxBinaryMessageBufferSize(1024);
        session.setMaxIdleTimeout(this.hub.limits().idleTimeout().multipliedBy(2).toMillis());
        final LiveConnection opened = this.hub.open(new SessionTransport(session), this.person, this.sessionId);
        if (opened == null) {
            return;
        }
        this.connection = opened;
        session.addMessageHandler(String.class, (MessageHandler.Whole<String>) text -> this.hub.receive(opened,
                text));
        session.addMessageHandler(ByteBuffer.class, (MessageHandler.Whole<ByteBuffer>) bytes -> close(session,
                LiveProtocol.BAD_MESSAGE, "Binary messages are not part of the protocol"));
    }

    /**
     * Tells the hub that the socket closed.
     *
     * @param session the socket
     * @param reason  why it closed
     */
    @Override
    public void onClose(@NotNull final Session session, @NotNull final CloseReason reason) {
        final LiveConnection closed = this.connection;
        if (closed != null) {
            this.hub.closed(closed);
        }
    }

    /**
     * Notes a failure of the socket; the container closes it afterwards.
     *
     * @param session the socket
     * @param failure what failed
     */
    @Override
    public void onError(@NotNull final Session session, @NotNull final Throwable failure) {
        LOG.debug("A live connection of {} failed", this.person.username(), failure);
    }

    /**
     * Closes a socket, ignoring a socket that is closed already.
     *
     * @param session the socket
     * @param code    the close code
     * @param reason  the reason
     */
    private static void close(@NotNull final Session session, final int code, @NotNull final String reason) {
        if (!session.isOpen()) {
            return;
        }
        try {
            session.close(new CloseReason(CloseReason.CloseCodes.getCloseCode(code), reason));
        } catch (final IOException exception) {
            LOG.debug("Closing a live connection failed", exception);
        }
    }

    /**
     * The hub's view of a container socket.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SessionTransport implements LiveTransport {

        /**
         * The socket.
         */
        @NotNull
        private final Session session;

        /**
         * Wraps a socket.
         *
         * @param session the socket
         */
        private SessionTransport(@NotNull final Session session) {
            this.session = session;
        }

        /**
         * Sends a text message asynchronously.
         *
         * @param text     the message
         * @param callback told once it was written or failed
         */
        @Override
        public void send(@NotNull final String text, @NotNull final Callback callback) {
            try {
                this.session.getAsyncRemote().sendText(text, result -> callback.done(result.isOK()));
            } catch (final IllegalStateException exception) {
                callback.done(false);
            }
        }

        /**
         * Closes the socket.
         *
         * @param code   the close code
         * @param reason the reason
         */
        @Override
        public void close(final int code, @NotNull final String reason) {
            LiveSocket.close(this.session, code, reason);
        }
    }
}
