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

package de.splatgames.parison.server.workspace.activity.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.workspace.activity.dto.ActivityViews;
import de.splatgames.parison.server.workspace.activity.service.ActivityService;
import de.splatgames.parison.server.workspace.activity.service.DailyActivity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The activity API: the recent changes of documents, over {@code /api/v1/changes}, the documents the user last
 * worked on, over {@code /api/v1/me/recent-documents}, and the changes per day, over
 * {@code /api/v1/activity/daily}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActivityService
 * @see DailyActivity
 */
@Tag(name = "Activity", description = "What changed in the user's projects and what the user last worked on.")
@RestController
public class ActivityController {

    /**
     * Answers the activity questions.
     */
    @NotNull
    private final ActivityService activity;

    /**
     * Counts the changes per day.
     */
    @NotNull
    private final DailyActivity daily;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param activity    answers the activity questions
     * @param daily       counts the changes per day
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ActivityController(@NotNull final ActivityService activity,
                              @NotNull final DailyActivity daily,
                              @NotNull final CurrentUser currentUser) {
        this.activity = Objects.requireNonNull(activity, "activity");
        this.daily = Objects.requireNonNull(daily, "daily");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the newest document changes in the user's projects.
     *
     * @param projectId only changes of this project, or {@code null} for every project
     * @param agent     only changes made by the agent with this connection id, or {@code null} for changes with or
     *                  without an agent
     * @param before    the id of the last change of the previous page, or {@code null} for the first page
     * @param limit     the page size, or {@code null} for 50
     * @return the changes, newest first
     */
    @NotNull
    @Operation(summary = "Lists recent document changes", description = "Returns the changes of documents in the "
            + "projects the user is a member of (every project for server administrators), newest first: who "
            + "created, imported, changed, renamed or deleted which document when. Changes made with an API token "
            + "count as the token's user; changes an agent made for a user name the user and the agent, and 'agent' "
            + "narrows the list to one agent's changes. Migrating a stored document to a newer data version is no "
            + "change. To page, "
            + "pass the id of the last change of a page as 'before'; the next page continues strictly after it, "
            + "without gaps or repeats while new changes arrive. A page shorter than the limit is the last one.")
    @ApiResponse(responseCode = "200", description = "The changes, newest first; empty if there are none.")
    @ApiResponse(responseCode = "404", description = "projectId names a project that does not exist or the user is "
            + "no member of.")
    @ApiResponse(responseCode = "422", description = "The limit is not between 1 and 200, or 'before' names no "
            + "change, for example because its project was deleted.")
    @GetMapping(path = "/api/v1/changes", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<ActivityViews.Change> changes(
            @Parameter(description = "Only changes of this project.") @Nullable
            @RequestParam(name = "projectId", required = false)
            final UUID projectId,
            @Parameter(description = "Only changes made by the agent with this connection id; absent for changes "
                    + "with or without an agent.") @Nullable @RequestParam(name = "agent", required = false)
            final UUID agent,
            @Parameter(description = "The id of the last change of the previous page; only older changes follow.")
            @Nullable @RequestParam(name = "before", required = false) final UUID before,
            @Parameter(description = "The page size: 1 to 200, 50 if absent.") @Nullable
            @RequestParam(name = "limit", required = false) final Integer limit) {
        return this.activity.changes(this.currentUser.require(), projectId, agent, before, limit);
    }

    /**
     * Counts the document changes per day of the last days.
     *
     * @param days      the number of days including today, or {@code null} for 30
     * @param group     what to group by, or {@code null} for {@code MODULE}
     * @param zone      the time zone of the days, or {@code null} for UTC
     * @param projectId only changes of this project, or {@code null} for every project
     * @return the days and one series per group
     */
    @NotNull
    @Operation(summary = "Counts document changes per day", description = "Counts the changes of documents (the "
            + "entries of GET /api/v1/changes) per calendar day of the last 'days' days, today included, in the "
            + "projects the user is a member of (every project for server administrators). Days are the local dates "
            + "in the time zone 'zone': a day runs from the first instant of its date in that zone to the first "
            + "instant of the next, so days with a daylight saving change are 23 or 25 hours long, and a change "
            + "counts on its local date. The counts come in one series per group: per MODULE (key the module id, "
            + "label its display name, or the id if the module is not installed), per PROJECT (key the project id, "
            + "label its current name), per USER (key the username, label the display name; both empty for changes "
            + "whose account no longer exists), or per KIND of change (key and label CREATED, IMPORTED, UPDATED, "
            + "RENAMED or DELETED). Only groups with at least one change appear, ordered by key; every series has "
            + "one count per day, aligned with 'days'.")
    @ApiResponse(responseCode = "200", description = "The days, oldest first, and the series.")
    @ApiResponse(responseCode = "404", description = "projectId names a project that does not exist or the user is "
            + "no member of.")
    @ApiResponse(responseCode = "422", description = "days is not between 1 and 366, group is none of MODULE, "
            + "PROJECT, USER and KIND, or zone is no time zone id.")
    @GetMapping(path = "/api/v1/activity/daily", produces = MediaType.APPLICATION_JSON_VALUE)
    public ActivityViews.Daily daily(
            @Parameter(description = "The number of days including today: 1 to 366, 30 if absent.") @Nullable
            @RequestParam(name = "days", required = false) final Integer days,
            @Parameter(description = "What the series are grouped by; MODULE if absent.",
                    schema = @Schema(type = "string", allowableValues = {"MODULE", "PROJECT", "USER", "KIND"}))
            @Nullable @RequestParam(name = "group", required = false) final String group,
            @Parameter(description = "The IANA time zone id the days are counted in, such as Europe/Berlin; UTC if "
                    + "absent.", example = "Europe/Berlin") @Nullable @RequestParam(name = "zone", required = false)
            final String zone,
            @Parameter(description = "Only changes of this project.") @Nullable
            @RequestParam(name = "projectId", required = false)
            final UUID projectId) {
        return this.daily.daily(this.currentUser.require(), days, group, zone, projectId);
    }

    /**
     * Lists the documents the user last opened or changed.
     *
     * @param limit the number of documents, or {@code null} for 10
     * @return the documents, most recently touched first
     */
    @NotNull
    @Operation(summary = "Lists the documents the user last worked on", description = "Returns the documents the "
            + "user last opened in the browser or changed, most recent first, from every project the user can still "
            + "see. Opening means fetching the document in a browser session; fetching it with an API token, as "
            + "tools and CI jobs do, does not count, and neither does importing an archive. Each document comes with "
            + "its summary, including who last changed it and its progress: a list of facets that count done of "
            + "total items, such as one LANGUAGE facet per target language of a translation table, whose id is a BCP "
            + "47 tag to show as the language's name in the user's interface language, or a PLAIN facet whose id is "
            + "shown as written. Unfinished work is a facet with done below total.")
    @ApiResponse(responseCode = "200", description = "The documents; empty if the user has not worked on any.")
    @ApiResponse(responseCode = "422", description = "The limit is not between 1 and 50.")
    @GetMapping(path = "/api/v1/me/recent-documents", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<ActivityViews.RecentDocument> recentDocuments(
            @Parameter(description = "The number of documents: 1 to 50, 10 if absent.") @Nullable
            @RequestParam(name = "limit", required = false) final Integer limit) {
        return this.activity.recentDocuments(this.currentUser.require(), limit);
    }
}
