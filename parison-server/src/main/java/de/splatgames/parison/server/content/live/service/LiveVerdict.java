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

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.NullNode;

/**
 * What a {@link LiveOpHandler} decided about one operation: accepted with the payload others receive, or rejected
 * with a reason.
 *
 * <p>An accepted operation may also carry what only its sender learns, in the acknowledgment ({@code echo}), and
 * notices for single people ({@code notices}), sent to that person's connections on the document and to nobody else.
 * Neither is kept for catch-up.
 *
 * @param data    the payload sent to the other subscribers when accepted, which may be a normalized form of what the
 *                client sent; {@code null} when rejected
 * @param reason  the reason sent to the client when rejected; {@code null} when accepted
 * @param echo    what the sender's acknowledgment carries as {@code data}, or {@code null} for nothing
 * @param notices a notice per person, by the person's id; empty for none
 * @param repeated whether the operation had landed before: only its sender is answered, with the echo of the first time
 *                 or what holds now
 * @param unsure   whether the database failed while the operation was stored, so it may have landed without anyone
 *                 having heard of it: the others read the document again once the database answers
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LiveVerdict(@Nullable JsonNode data,
                          @Nullable String reason,
                          @Nullable JsonNode echo,
                          @NotNull @Unmodifiable Map<UUID, JsonNode> notices,
                          boolean repeated,
                          boolean unsure) {

    /**
     * The form of a reason: lower-case words joined by hyphens, as in {@code layer-locked}.
     */
    @NotNull
    private static final Pattern REASON = Pattern.compile("[a-z][a-z0-9-]{0,63}");

    /**
     * Checks that exactly one of the two parts is present and that a reason has the expected form.
     *
     * @throws IllegalArgumentException if both or neither part is present, or the reason is not lower-case words
     *                                  joined by hyphens of at most 64 characters
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LiveVerdict {
        notices = Map.copyOf(Objects.requireNonNull(notices, "notices"));
        if (data == null && (echo != null || !notices.isEmpty())) {
            throw new IllegalArgumentException("A rejection carries no echo and no notices");
        }
        if ((data == null) == (reason == null)) {
            throw new IllegalArgumentException("A verdict carries either data or a reason");
        }
        if (reason != null && !REASON.matcher(reason).matches()) {
            throw new IllegalArgumentException("\"" + reason + "\" is not a valid rejection reason");
        }
    }

    /**
     * Creates a verdict without an echo or notices.
     *
     * @param data   the payload of an accepted operation, or {@code null}
     * @param reason the reason of a rejection, or {@code null}
     * @throws IllegalArgumentException if both or neither part is present, or the reason has another form
     */
    public LiveVerdict(@Nullable final JsonNode data, @Nullable final String reason) {
        this(data, reason, null, Map.of(), false, false);
    }

    /**
     * Accepts an operation with an echo for its sender and notices for single people.
     *
     * @param data    the payload the other subscribers receive
     * @param echo    what the sender's acknowledgment carries, or {@code null}
     * @param notices a notice per person id
     * @return the verdict
     * @throws NullPointerException if {@code data} or {@code notices} is {@code null}
     */
    @NotNull
    public static LiveVerdict accept(@NotNull final JsonNode data,
                                     @Nullable final JsonNode echo,
                                     @NotNull final Map<UUID, JsonNode> notices) {
        return new LiveVerdict(Objects.requireNonNull(data, "data"), null, echo, notices, false, false);
    }

    /**
     * Accepts an operation that had landed before and changed nothing now.
     *
     * @param echo what the sender's acknowledgment carried the first time, or {@code null}
     * @return the verdict
     */
    @NotNull
    public static LiveVerdict repeated(@Nullable final JsonNode echo) {
        return new LiveVerdict(NullNode.getInstance(), null, echo, Map.of(), true, false);
    }

    /**
     * Accepts an operation that landed just now although storing it reported a failure, so nobody heard of it yet.
     *
     * @param echo what the sender's acknowledgment carries, or {@code null}
     * @return the verdict
     */
    @NotNull
    public static LiveVerdict repeatedUnheard(@Nullable final JsonNode echo) {
        return new LiveVerdict(NullNode.getInstance(), null, echo, Map.of(), true, true);
    }

    /**
     * Rejects an operation as {@link LiveProtocol#BUSY} of which nobody knows whether it landed.
     *
     * @return the verdict
     */
    @NotNull
    public static LiveVerdict busyUnsure() {
        return new LiveVerdict(null, LiveProtocol.BUSY, null, Map.of(), false, true);
    }

    /**
     * Accepts an operation.
     *
     * @param data the payload the other subscribers receive
     * @return the verdict
     * @throws NullPointerException if {@code data} is {@code null}
     */
    @NotNull
    public static LiveVerdict accept(@NotNull final JsonNode data) {
        return new LiveVerdict(Objects.requireNonNull(data, "data"), null);
    }

    /**
     * Rejects an operation.
     *
     * @param reason the reason the client receives, lower-case words joined by hyphens
     * @return the verdict
     * @throws NullPointerException     if {@code reason} is {@code null}
     * @throws IllegalArgumentException if {@code reason} has another form
     */
    @NotNull
    public static LiveVerdict reject(@NotNull final String reason) {
        return new LiveVerdict(null, Objects.requireNonNull(reason, "reason"));
    }

    /**
     * Tells whether the operation was accepted.
     *
     * @return {@code true} if it carries data
     */
    public boolean accepted() {
        return this.data != null;
    }
}
