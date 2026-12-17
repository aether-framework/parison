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

package de.splatgames.parison.server.platform.releases.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.releases.dto.ReleaseViews;
import de.splatgames.parison.server.platform.releases.service.News;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The news for the signed-in person in a project at {@code GET /api/v1/projects/{projectId}/news}, the record of
 * what they heard at {@code PUT /api/v1/me/releases/seen}, and their switch for the page of news at
 * {@code /api/v1/me/whats-new}.
 *
 * <p>Every endpoint concerns the signed-in person only; nobody else learns what a person read. Every refusal is an
 * RFC 9457 problem document. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see News
 */
@Tag(name = "What's new", description = "What changed for the signed-in person, once, and only what concerns them.")
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class NewsController {

    /**
     * Builds the news and records what was heard.
     */
    @NotNull
    private final News news;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param news        builds the news and records what was heard
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public NewsController(@NotNull final News news, @NotNull final CurrentUser currentUser) {
        this.news = Objects.requireNonNull(news, "news");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns what the signed-in person should hear about now in a project.
     *
     * @param projectId the project
     * @return the news
     */
    @NotNull
    @Operation(summary = "Returns the news for the signed-in person in a project",
            description = "Returns what changed in Parison and in the modules turned on in the project since the "
                    + "person last heard, filtered to what concerns them there: entries for their activities, for "
                    + "the document types they work with, and for everyone; a viewer hears only entries for "
                    + "everyone, and nobody hears entries for administrators alone here. The first call for an owner "
                    + "the person has no state for records a baseline silently: the running version for a person "
                    + "whose account is newer, so a new person hears nothing of the past, otherwise the version it "
                    + "replaced. An entry the person heard in another project is not told again. page is true when "
                    + "there is a highlight for them and their switch is on; open the page only when they land on "
                    + "the project's start, never over open work. A patch release never has highlights. Once the "
                    + "page was shown, send the project, owners and highlights: true to PUT "
                    + "/api/v1/me/releases/seen; once the changelog was shown for the project, send the project and "
                    + "the owners it showed.")
    @ApiResponse(responseCode = "200", description = "The news.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the person cannot reach it.")
    @GetMapping("/projects/{projectId}/news")
    public ReleaseViews.News news(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId) {
        return this.news.news(projectId, this.currentUser.require());
    }

    /**
     * Records the news the signed-in person heard in a project, up to versions of owners.
     *
     * @param body the project, the owners and versions, and whether only the page's highlights were heard
     * @return no content
     */
    @NotNull
    @Operation(summary = "Records which news the signed-in person heard",
            description = "Records, on every device, that the person heard in the project what concerns them there "
                    + "of each owner up to the version given: every such entry, or with highlights: true only the "
                    + "highlights on the cards of the page of news. Each entry counts by itself, so news that "
                    + "concerns the person only in another project still waits there; an owner's recorded version "
                    + "rises once nothing up to it is left unheard in any of their projects and never goes down. "
                    + "Send it once the page of news was shown (highlights: true) or the changelog was shown for "
                    + "the project.")
    @ApiResponse(responseCode = "204", description = "Recorded.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the person cannot reach it.")
    @ApiResponse(responseCode = "422", description = "No project, no owner, more than 100, an owner the server does "
            + "not run, or a version that is malformed or above the running one.")
    @PutMapping(path = "/me/releases/seen", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> markSeen(@NotNull @RequestBody final ReleaseViews.MarkSeen body) {
        this.news.markSeen(body, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }

    /**
     * Returns the signed-in person's switch for the page of news.
     *
     * @return the switch
     */
    @NotNull
    @Operation(summary = "Returns whether the page of news opens for the signed-in person",
            description = "On unless the person turned it off under Your account. Off, no page of news opens; the "
                    + "quiet line on the project's start stays.")
    @ApiResponse(responseCode = "200", description = "The switch.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping("/me/whats-new")
    public ReleaseViews.Setting setting() {
        return this.news.setting(this.currentUser.require());
    }

    /**
     * Changes the signed-in person's switch for the page of news.
     *
     * @param body the switch
     * @return the switch after the change
     */
    @NotNull
    @Operation(summary = "Changes whether the page of news opens for the signed-in person",
            description = "Stores the person's switch on the server, so it holds on every device.")
    @ApiResponse(responseCode = "200", description = "The switch after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "422", description = "showPage is missing.")
    @PutMapping(path = "/me/whats-new", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ReleaseViews.Setting changeSetting(@NotNull @RequestBody final ReleaseViews.Setting body) {
        return this.news.changeSetting(body, this.currentUser.require());
    }
}
