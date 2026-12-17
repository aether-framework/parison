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

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;

/**
 * The tool calls running now, so a client's {@code notifications/cancelled} finds the call it names.
 *
 * <p>A call is keyed by its connection and its JSON-RPC request id: request ids are chosen by clients, so another
 * connection that names the same id never reaches this connection's call. An entry lives exactly as long as its
 * request; a notification for a call that ended or never ran does nothing, as the protocol asks.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InFlightCalls {

    /**
     * The running calls by connection and request id.
     */
    @NotNull
    private final Map<Key, RequestCancellation> running = new ConcurrentHashMap<>();

    /**
     * Creates an empty registry.
     */
    public InFlightCalls() {
    }

    /**
     * Registers a running call; the returned handle removes it again.
     *
     * @param connectionId the connection
     * @param requestId    the request id as JSON text, such as {@code 7} or {@code "a"}
     * @param cancellation the call's cancellation
     * @return closes the registration
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Registration register(@NotNull final UUID connectionId,
                                  @NotNull final String requestId,
                                  @NotNull final RequestCancellation cancellation) {
        final Key key = new Key(Objects.requireNonNull(connectionId, "connectionId"),
                Objects.requireNonNull(requestId, "requestId"));
        this.running.put(key, Objects.requireNonNull(cancellation, "cancellation"));
        return () -> this.running.remove(key, cancellation);
    }

    /**
     * Cancels a running call of a connection.
     *
     * @param connectionId the connection
     * @param requestId    the request id as JSON text
     * @return {@code true} if a running call was found
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean cancel(@NotNull final UUID connectionId, @NotNull final String requestId) {
        final RequestCancellation found = this.running.get(new Key(Objects.requireNonNull(connectionId,
                "connectionId"), Objects.requireNonNull(requestId, "requestId")));
        if (found == null) {
            return false;
        }
        found.cancel();
        return true;
    }

    /**
     * Returns how many calls run now.
     *
     * @return the number
     */
    public int size() {
        return this.running.size();
    }

    /**
     * A running call's key.
     *
     * @param connectionId the connection
     * @param requestId    the request id as JSON text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Key(@NotNull UUID connectionId, @NotNull String requestId) {
    }

    /**
     * Ends a call's registration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Registration extends AutoCloseable {

        /**
         * Removes the call from the registry; calling it again does nothing.
         */
        @Override
        void close();
    }
}
