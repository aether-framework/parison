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

package de.splatgames.parison.server.workspace.onboarding.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.workspace.onboarding.dto.OnboardingViews;
import de.splatgames.parison.server.workspace.onboarding.service.Onboarding;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The person's welcome at {@code /api/v1/me/welcome}, and the answers a project's onboarding can take over at
 * {@code GET /api/v1/projects/{projectId}/me/onboarding/prefill}.
 *
 * <p>Every endpoint concerns the signed-in person only. Every refusal is an RFC 9457 problem document. The controller
 * is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Onboarding
 */
@Tag(name = "Onboarding", description = "What the first minutes of a person need from the server.")
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class OnboardingController {

    /**
     * Keeps the welcome and proposes earlier answers.
     */
    @NotNull
    private final Onboarding onboarding;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param onboarding  keeps the welcome and proposes earlier answers
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public OnboardingController(@NotNull final Onboarding onboarding, @NotNull final CurrentUser currentUser) {
        this.onboarding = Objects.requireNonNull(onboarding, "onboarding");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns whether the signed-in person was welcomed on the server.
     *
     * @return the welcome
     */
    @NotNull
    @Operation(summary = "Returns whether the signed-in person was welcomed",
            description = "Tells whether the signed-in person has seen their first screen on this server. While "
                    + "firstWelcomedAt is null, the start shows that screen instead of opening the last project: a "
                    + "first project to set up for the first administrator, the onboarding of a project the person "
                    + "was added to, or a page saying nobody has added them to a project yet.")
    @ApiResponse(responseCode = "200", description = "The welcome.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping("/me/welcome")
    public OnboardingViews.Welcome welcome() {
        return this.onboarding.welcome(this.currentUser.require());
    }

    /**
     * Marks the signed-in person welcomed.
     *
     * @return the welcome with the time of the first mark
     */
    @NotNull
    @Operation(summary = "Marks the signed-in person welcomed",
            description = "Records that the signed-in person has seen their first screen. The first call sets "
                    + "firstWelcomedAt; later calls keep it and change nothing, so a client may call it whenever the "
                    + "first screen is left, by finishing it or by choosing Later.")
    @ApiResponse(responseCode = "200", description = "The welcome, with the time of the first mark.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @PutMapping("/me/welcome")
    public OnboardingViews.Welcome markWelcomed() {
        return this.onboarding.markWelcomed(this.currentUser.require());
    }

    /**
     * Proposes the answers of the project the signed-in person worked in last.
     *
     * @param projectId the project the person is entering
     * @return the proposal
     */
    @NotNull
    @Operation(summary = "Proposes earlier answers for a project's onboarding",
            description = "Needs the project role VIEWER. Looks through the projects the signed-in person can "
                    + "still reach, visited latest first, for the first one in which they chose what they do, and "
                    + "returns those activities whose module is turned on in this project and still declares them, "
                    + "and their language there if this project ships it. Onboarding proposes them with one click; "
                    + "nothing is written. 'from' is null when no earlier answer fits.")
    @ApiResponse(responseCode = "200", description = "The proposal.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @GetMapping("/projects/{projectId}/me/onboarding/prefill")
    public OnboardingViews.Prefill prefill(@Parameter(description = "The project id.") @NotNull
                                           @PathVariable("projectId")
                                           final UUID projectId) {
        return this.onboarding.prefill(projectId, this.currentUser.require());
    }
}
