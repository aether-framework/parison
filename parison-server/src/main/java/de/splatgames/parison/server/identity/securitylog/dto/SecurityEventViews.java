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

package de.splatgames.parison.server.identity.securitylog.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The response bodies of the security log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SecurityEventViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private SecurityEventViews() {
    }

    /**
     * A person named in an entry.
     *
     * @param username    the username the account had when the entry was written
     * @param displayName the account's display name now, or {@code null} if the account no longer exists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SecurityEventPerson", description = "A person named in a security log entry.")
    public record Person(
            @Schema(description = "The username the account had when the entry was written.", example = "aiko")
            @NotNull String username,
            @Schema(description = "The account's display name now; absent if the account no longer exists.",
                    example = "Aiko", nullable = true) @Nullable String displayName) {
    }

    /**
     * One entry of the security log.
     *
     * @param id         the entry number, higher for later entries
     * @param occurredAt when it happened
     * @param kind       what happened, for example {@code SIGN_IN_FAILED}
     * @param via        through what: {@code BROWSER}, {@code API_TOKEN}, {@code HOST} or {@code SERVER}
     * @param actor      who acted, or {@code null} if nobody signed in acted
     * @param subject    whose account it concerns, or {@code null}
     * @param address    the network address of the request, or {@code null}
     * @param userAgent  the user agent of the request, or {@code null}
     * @param details    further short facts by name; never a secret
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SecurityEvent", description = "One entry of the security log.")
    public record Event(
            @Schema(description = "The entry number, higher for later entries.", example = "42") long id,
            @Schema(description = "When it happened.") @NotNull Instant occurredAt,
            @Schema(description = "What happened.", example = "SIGN_IN_FAILED") @NotNull String kind,
            @Schema(description = "Through what it happened.", allowableValues = {"BROWSER", "API_TOKEN", "AGENT",
                "HOST", "SERVER"}) @NotNull String via,
            @Schema(description = "Who acted; absent if nobody signed in acted.", nullable = true)
            @Nullable Person actor,
            @Schema(description = "Whose account it concerns; absent if none.", nullable = true)
            @Nullable Person subject,
            @Schema(description = "The network address of the request; absent outside a request.", nullable = true)
            @Nullable String address,
            @Schema(description = "The user agent of the request; absent outside a request.", nullable = true)
            @Nullable String userAgent,
            @Schema(description = "Further short facts by name, for example the sign-in method; never a secret.")
            @NotNull @Unmodifiable Map<String, String> details) {
    }

    /**
     * A page of the security log, newest entry first.
     *
     * @param events the entries
     * @param next   the value of {@code before} that reads the next, older page, or {@code null} if this is the last
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SecurityEventPage", description = "A page of the security log, newest entry first.")
    public record Page(
            @Schema(description = "The entries, newest first.") @NotNull @Unmodifiable List<Event> events,
            @Schema(description = "The value of 'before' that reads the next, older page; absent on the last page.",
                    nullable = true) @Nullable Long next) {
    }
}
