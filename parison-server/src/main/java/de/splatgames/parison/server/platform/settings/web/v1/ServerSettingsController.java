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

package de.splatgames.parison.server.platform.settings.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import de.splatgames.parison.server.platform.settings.dto.ServerSettingsViews;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets server administrators read and change the server settings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServerSettings
 */
@Tag(name = "Server settings", description = "The public address, the email server, the sign-in policies and the "
        + "limits of stored files.")
@RestController
@RequestMapping(path = "/api/v1/server/settings", produces = MediaType.APPLICATION_JSON_VALUE)
public class ServerSettingsController {

    /**
     * Reads and changes the settings.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Asks for a fresh proof before sensitive changes.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Creates the controller.
     *
     * @param settings    reads and changes the settings
     * @param currentUser returns the account of the current request
     * @param factors     asks for a fresh proof before sensitive changes
     * @throws NullPointerException if an argument is {@code null}
     */
    public ServerSettingsController(@NotNull final ServerSettings settings, @NotNull final CurrentUser currentUser,
                                    @NotNull final SecondFactors factors) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.factors = Objects.requireNonNull(factors, "factors");
    }

    /**
     * Returns the settings.
     *
     * @return the settings, without any secret
     */
    @NotNull
    @Operation(summary = "Returns the server settings", description = "Secrets such as the email server's password "
            + "are never returned; 'passwordSet' tells whether one is stored.")
    @ApiResponse(responseCode = "200", description = "The settings.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @GetMapping
    public ServerSettingsViews.Settings settings() {
        return this.settings.view(this.currentUser.require());
    }

    /**
     * Changes settings.
     *
     * @param body the change; absent values stay as they are
     * @return the settings after the change
     */
    @NotNull
    @Operation(summary = "Changes the server settings", description = "Absent values stay as they are. Every value "
            + "is checked before anything is stored, so a change with one invalid value changes nothing. Each "
            + "changed setting is written to the security log, secrets without their value.")
    @ApiResponse(responseCode = "200", description = "The settings after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "422", description = "A value breaks a rule.")
    @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ServerSettingsViews.Settings change(@NotNull @RequestBody final ServerSettingsViews.Change body) {
        this.factors.requireSensitiveAdministration();
        return this.settings.change(this.currentUser.require(), body);
    }
}
