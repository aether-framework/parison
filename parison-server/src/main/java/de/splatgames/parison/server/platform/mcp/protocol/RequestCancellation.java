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

import de.splatgames.parison.server.platform.mcp.tool.Cancellation;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells one request's tool call whether its client gave up on it.
 *
 * <p>A client cancels in one of two ways: it sends {@code notifications/cancelled} naming the request (the legacy
 * generation's way, accepted from both), or it closes the response stream (the way of Streamable HTTP). A closed
 * stream can only be noticed by writing to it, so when the client asked for progress, and the response is therefore a
 * stream, every check first writes a progress notification and then asks the response whether the write failed. A
 * call answered with one JSON body has nothing to write before its result; there only the notification cancels.
 *
 * <p>Thread-safe: the notification arrives on another request's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InFlightCalls
 */
public final class RequestCancellation implements Cancellation {

    /**
     * Whether a notification cancelled the call.
     */
    @NotNull
    private final AtomicBoolean notified = new AtomicBoolean();

    /**
     * Tells whether a write to the response failed.
     */
    @NotNull
    private final BooleanSupplier disconnected;

    /**
     * Writes a progress notification before a check, or {@code null} while the response is not a stream.
     */
    @Nullable
    private volatile Runnable probe;

    /**
     * Creates the cancellation of one request.
     *
     * @param disconnected tells whether a write to the response failed
     */
    public RequestCancellation(@NotNull final BooleanSupplier disconnected) {
        this.disconnected = disconnected;
    }

    /**
     * Marks the call as cancelled by its client's notification.
     */
    public void cancel() {
        this.notified.set(true);
    }

    /**
     * Sets what writes to the response stream before each check.
     *
     * @param probe writes a progress notification, or {@code null} for none
     */
    public void probe(@Nullable final Runnable probe) {
        this.probe = probe;
    }

    /**
     * Tells whether the call was cancelled, first writing to the stream if there is one.
     *
     * @return {@code true} if the client cancelled or its stream is closed
     */
    @Override
    public boolean cancelled() {
        if (this.notified.get()) {
            return true;
        }
        final Runnable write = this.probe;
        if (write != null) {
            try {
                write.run();
            } catch (final RuntimeException closed) {
                return true;
            }
        }
        return this.notified.get() || this.disconnected.getAsBoolean();
    }
}
