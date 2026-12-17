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

package de.splatgames.parison.server.content.live.service;

import org.jetbrains.annotations.NotNull;

/**
 * The socket below one live connection, as the hub sees it.
 *
 * <p>The hub never has more than one send outstanding per transport: it calls {@link #send(String, Callback)} again
 * only after the callback of the previous send ran. Implementations may complete the callback on any thread,
 * including the calling one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiveHub
 */
public interface LiveTransport {

    /**
     * Sends one text message.
     *
     * @param text     the message
     * @param callback told once the message was written or could not be
     */
    void send(@NotNull final String text, @NotNull final Callback callback);

    /**
     * Closes the socket with a close code and a reason; closing a closed socket does nothing.
     *
     * @param code   the close code
     * @param reason the reason, at most 123 bytes of UTF-8
     */
    void close(final int code, @NotNull final String reason);

    /**
     * Hears how one send ended.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Callback {

        /**
         * Tells how the send ended.
         *
         * @param sent {@code true} if the message was written, {@code false} if the socket failed
         */
        void done(final boolean sent);
    }
}
