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

package de.splatgames.parison.server.identity.securitylog.web.v1;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.securitylog.dto.SecurityEventViews;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets server administrators read the security log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SecurityEvents
 */
@Tag(name = "Security log", description = "What happened to accounts, sign-ins and the server's settings.")
@RestController
@RequestMapping(path = "/api/v1/security-events", produces = MediaType.APPLICATION_JSON_VALUE)
public class SecurityEventController {

    /**
     * Reads the log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param events      reads the log
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecurityEventController(@NotNull final SecurityEvents events, @NotNull final CurrentUser currentUser) {
        this.events = Objects.requireNonNull(events, "events");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns a page of the security log, newest first.
     *
     * @param person the username of a person who acted or whom the entry concerns, or {@code null}
     * @param kinds  the kinds to return, or {@code null} for every kind
     * @param since  only entries after this time, or {@code null}
     * @param until  only entries at or before this time, or {@code null}
     * @param before only entries numbered below this one, or {@code null}
     * @param limit  the largest number of entries, or {@code null} for the default
     * @return the page
     * @throws ApiException with status 422 if a kind is unknown or the limit is out of range
     */
    @NotNull
    @Operation(summary = "Reads the security log", description = "Newest entry first. Every filter is optional and "
            + "all given filters must match. 'person' matches entries in which the person acted or which concern "
            + "their account; a username that no account has any more matches the entries written while it had "
            + "one. Read older pages by sending the previous page's 'next' as 'before'. Entries never hold a "
            + "secret.")
    @ApiResponse(responseCode = "200", description = "The page.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "422", description = "A kind is unknown, or the limit is outside 1 to 200.")
    @GetMapping
    public SecurityEventViews.Page page(
            @Parameter(description = "The username of a person who acted or whose account the entry concerns.",
                    example = "aiko") @Nullable @RequestParam(name = "person", required = false) final String person,
            @Parameter(description = "Kinds to return, for example SIGN_IN_FAILED; repeat the parameter for "
                    + "several. Absent: every kind.") @Nullable @RequestParam(name = "kind", required = false)
            final List<String> kinds,
            @Parameter(description = "Only entries after this time (ISO-8601).") @Nullable
            @RequestParam(name = "since", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            final Instant since,
            @Parameter(description = "Only entries at or before this time (ISO-8601).") @Nullable
            @RequestParam(name = "until", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            final Instant until,
            @Parameter(description = "Only entries numbered below this one: the 'next' of the previous page.")
            @Nullable @RequestParam(name = "before", required = false) final Long before,
            @Parameter(description = "The largest number of entries, 1 to 200; 50 if absent.") @Nullable
            @RequestParam(name = "limit", required = false) final Integer limit) {
        final int size = limit == null ? SecurityEvents.DEFAULT_PAGE : limit;
        if (size < 1 || size > SecurityEvents.MAX_PAGE) {
            throw ApiException.invalid("The limit " + size + " is outside 1 to " + SecurityEvents.MAX_PAGE);
        }
        final Set<SecurityEventKind> wanted = EnumSet.noneOf(SecurityEventKind.class);
        for (final String kind : kinds == null ? List.<String>of() : kinds) {
            try {
                wanted.add(SecurityEventKind.valueOf(kind));
            } catch (final IllegalArgumentException exception) {
                throw ApiException.invalid("There is no kind of security event " + kind);
            }
        }
        return this.events.page(this.currentUser.require(), new SecurityEvents.Filter(person, wanted, since, until,
                before, size));
    }
}
