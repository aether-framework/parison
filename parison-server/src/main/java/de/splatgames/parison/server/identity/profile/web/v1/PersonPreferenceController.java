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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * The signed-in person's preferences that apply in every project, at {@code /api/v1/me/preferences}.
 *
 * <p>Everyone reads and writes only their own. Every refusal is an RFC 9457 problem document. The controller is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PreferenceService
 */
@Tag(name = "Profile")
@RestController
@RequestMapping(path = "/api/v1/me/preferences", produces = MediaType.APPLICATION_JSON_VALUE)
public class PersonPreferenceController {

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
     * @param preferences keeps the preferences
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public PersonPreferenceController(@NotNull final PreferenceService preferences,
                                      @NotNull final CurrentUser currentUser) {
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns the person's preferences in every project.
     *
     * @return the preferences by namespace
     */
    @NotNull
    @Operation(summary = "Returns the person's preferences for every project", description = "Returns the "
            + "preferences of the signed-in person that apply in every project, one JSON object per namespace.")
    @ApiResponse(responseCode = "200", description = "The preferences.")
    @GetMapping
    public ProfileViews.PersonPreferences get() {
        return new ProfileViews.PersonPreferences(this.preferences.all(null, this.currentUser.require()));
    }

    /**
     * Merges a change into one namespace of the person's preferences in every project.
     *
     * @param namespace the namespace
     * @param module    the module that writes, from the header
     * @param age       how many milliseconds ago the change was made, from the header, or {@code null} for now
     * @param body      the keys to set, with {@code null} for those to remove
     * @return the namespace's preferences after the change
     */
    @NotNull
    @Operation(summary = "Changes the person's preferences of one namespace for every project", description = "As "
            + "the project preferences: the keys of the body are merged in, null removes a key, the Parison-Module "
            + "header must name the namespace, and the stored object is at most 16 KiB.")
    @ApiResponse(responseCode = "200", description = "The namespace's preferences after the change.")
    @ApiResponse(responseCode = "403", description = "The header is missing or names another module than the "
            + "namespace.")
    @ApiResponse(responseCode = "413", description = "The preferences of the namespace would exceed 16 KiB.")
    @ApiResponse(responseCode = "422", description = "The namespace is malformed, the body is no JSON object, or a "
            + "key is empty or longer than 128 characters, or the age is negative.")
    @PatchMapping(path = "/{namespace}", consumes = {MediaType.APPLICATION_JSON_VALUE, "application/merge-patch+json"})
    public JsonNode patch(
            @Parameter(description = "'shell' or a module id.", example = "acme.quests") @NotNull
            @PathVariable("namespace")
            final String namespace,
            @Parameter(description = "The module that writes: the namespace itself.", example = "acme.quests")
            @Nullable @RequestHeader(name = ProfileController.MODULE_HEADER, required = false) final String module,
            @Parameter(description = "How many milliseconds ago the change was made, for one written late; a key "
                    + "whose last change is newer keeps its value.", example = "30000")
            @Nullable @RequestHeader(name = ProfileController.CHANGE_AGE_HEADER, required = false) final Long age,
            @Nullable @RequestBody final JsonNode body) {
        return this.preferences.patch(null, namespace, module, body, age, this.currentUser.require());
    }
}
