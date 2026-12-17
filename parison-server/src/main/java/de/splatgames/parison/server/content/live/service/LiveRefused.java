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

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Says that an operation stored in a caller's transaction was refused, with the reason the live channel would have
 * sent its sender.
 *
 * <p>Thrown by {@link LiveBatch#store} and {@link LiveOpHandler#store}; the caller rolls its transaction back, so
 * nothing of what it stored before stays, and the refused operation is never broadcast.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveRefused extends RuntimeException {

    /**
     * The serial form's version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The reason, as a nack names it, such as {@code conflict} or {@code read-only}.
     */
    @NotNull
    private final String reason;

    /**
     * Creates the refusal.
     *
     * @param reason the reason, as a nack names it
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public LiveRefused(@NotNull final String reason) {
        this(reason, null);
    }

    /**
     * Creates the refusal with what explains it.
     *
     * @param reason the reason, as a nack names it
     * @param detail a sentence that explains the reason, or {@code null} for none
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public LiveRefused(@NotNull final String reason, @Nullable final String detail) {
        super(detail == null ? Objects.requireNonNull(reason, "reason") : reason + ": " + detail, null, false,
                false);
        this.reason = reason;
    }

    /**
     * Returns the reason.
     *
     * @return the reason, as a nack names it
     */
    @NotNull
    public String reason() {
        return this.reason;
    }
}
