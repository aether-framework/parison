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

package de.splatgames.parison.server.identity.profile.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.profile.dto.ProfileViews;
import de.splatgames.parison.server.identity.profile.service.PreferenceService;
import de.splatgames.parison.server.identity.profile.service.ProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * The signed-in person's profile and preferences in a project, at {@code /api/v1/projects/{projectId}/me}.
 *
 * <p>Every endpoint needs the project role {@code VIEWER}; a user who is no member gets {@code 404}. Everyone reads
 * and writes only their own profile. Every refusal is an RFC 9457 problem document. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProfileService
 * @see PreferenceService
 */
@Tag(name = "Profile", description = "How the signed-in person works in a project: the activities they chose, "
        + "onboarding, where they left off, and their preferences.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/me", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProfileController {

    /**
     * The header in which a request names the module that writes preferences.
     */
    public static final String MODULE_HEADER = "Parison-Module";

    /**
     * The request header that says how many milliseconds ago a preference change was made, for one written late.
     */
    public static final String CHANGE_AGE_HEADER = "Parison-Change-Age";

    /**
     * Keeps the profiles.
     */
    @NotNull
    private final ProfileService profiles;

    /**
     * Keeps the preferences.
     */
    @NotNull
    private final PreferenceService preferences;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param profiles    keeps the profiles
     * @param preferences keeps the preferences
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProfileController(@NotNull final ProfileService profiles,
                             @NotNull final PreferenceService preferences,
                             @NotNull final CurrentUser currentUser) {
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns the person's profile in the project.
     *
     * @param projectId the project id
     * @return the profile
     */
    @NotNull
    @Operation(summary = "Returns the person's profile in a project", description = "Returns the activities the "
            + "signed-in person chose, how far onboarding got, the latest resume point, their preferences in the "
            + "project by namespace, and what the person who added them suggested. A person who never changed "
            + "anything gets an empty profile, with null activities.")
    @ApiResponse(responseCode = "200", description = "The profile.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @GetMapping("/profile")
    public ProfileViews.Profile get(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId) {
        return this.profiles.get(projectId, this.currentUser.require());
    }

    /**
     * Changes the person's activities or onboarding state.
     *
     * @param projectId the project id
     * @param body      the change
     * @return the profile after the change
     */
    @NotNull
    @Operation(summary = "Changes the person's profile in a project", description = "Changes the chosen activities, "
            + "the onboarding state or both; absent fields stay as they are. Activities are not checked against "
            + "installed modules, so a choice survives a module being turned off and on again.")
    @ApiResponse(responseCode = "200", description = "The profile after the change.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "422", description = "An activity id is malformed, or there are more than 64.")
    @PutMapping(path = "/profile", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProfileViews.Profile update(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @NotNull @RequestBody final ProfileViews.UpdateProfile body) {
        return this.profiles.update(projectId, body, this.currentUser.require());
    }

    /**
     * Replaces the person's resume point in the project.
     *
     * @param projectId the project id
     * @param body      the resume point
     * @return the profile after the change
     */
    @NotNull
    @Operation(summary = "Records where the person is working", description = "Replaces the person's resume point "
            + "with the one a module's view reports: the view's words for the place and the intent that opens it "
            + "there again. Clients send it at most every ten seconds; the latest one wins.")
    @ApiResponse(responseCode = "200", description = "The profile after the change.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "422", description = "The module, document or label is missing or malformed, or "
            + "the intent or the label's values break a limit.")
    @PutMapping(path = "/profile/resume", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProfileViews.Profile resume(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @NotNull @RequestBody final ProfileViews.ResumePoint body) {
        return this.profiles.resume(projectId, body, this.currentUser.require());
    }

    /**
     * Removes the person's resume point in the project.
     *
     * @param projectId the project id
     * @return the profile after the change
     */
    @NotNull
    @Operation(summary = "Forgets where the person was working", description = "Removes the resume point, for "
            + "example when the view has nothing to come back to.")
    @ApiResponse(responseCode = "200", description = "The profile after the change.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @DeleteMapping("/profile/resume")
    public ProfileViews.Profile forgetResume(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId) {
        return this.profiles.resume(projectId, null, this.currentUser.require());
    }

    /**
     * Merges a change into one namespace of the person's preferences in the project.
     *
     * @param projectId the project id
     * @param namespace the namespace
     * @param module    the module that writes, from the header
     * @param age       how many milliseconds ago the change was made, from the header, or {@code null} for now
     * @param body      the keys to set, with {@code null} for those to remove
     * @return the namespace's preferences after the change
     */
    @NotNull
    @Operation(summary = "Changes the person's preferences of one namespace in a project", description = "Merges "
            + "the keys of the body into the namespace's preferences: a key with a value replaces that key, a key "
            + "with null removes it, other keys stay. The namespace is 'shell' for the shell's own preferences or a "
            + "module id; the Parison-Module header names the module that writes, and must be the namespace. The "
            + "stored object is at most 16 KiB. Preferences are never permissions.")
    @ApiResponse(responseCode = "200", description = "The namespace's preferences after the change.")
    @ApiResponse(responseCode = "403", description = "The header is missing or names another module than the "
            + "namespace.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "413", description = "The preferences of the namespace would exceed 16 KiB.")
    @ApiResponse(responseCode = "422", description = "The namespace is malformed, the body is no JSON object, or a "
            + "key is empty or longer than 128 characters, or the age is negative.")
    @PatchMapping(path = "/preferences/{namespace}",
            consumes = {MediaType.APPLICATION_JSON_VALUE, "application/merge-patch+json"})
    public JsonNode patch(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "'shell' or a module id.", example = "acme.quests") @NotNull
            @PathVariable("namespace")
            final String namespace,
            @Parameter(description = "The module that writes: the namespace itself.", example = "acme.quests")
            @Nullable @RequestHeader(name = MODULE_HEADER, required = false) final String module,
            @Parameter(description = "How many milliseconds ago the change was made, for one written late; a key "
                    + "whose last change is newer keeps its value.", example = "30000")
            @Nullable @RequestHeader(name = CHANGE_AGE_HEADER, required = false) final Long age,
            @Nullable @RequestBody final JsonNode body) {
        return this.preferences.patch(projectId, namespace, module, body, age, this.currentUser.require());
    }
}
