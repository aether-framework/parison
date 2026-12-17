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

package de.splatgames.parison.server.platform.mail.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.mail.dto.MailViews;
import de.splatgames.parison.server.platform.mail.service.Mailer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets server administrators check that the email server settings work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Mailer
 */
@Tag(name = "Server settings")
@RestController
@RequestMapping(path = "/api/v1/server/settings/email", produces = MediaType.APPLICATION_JSON_VALUE)
public class MailController {

    /**
     * Sends the test email.
     */
    @NotNull
    private final Mailer mailer;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param mailer      sends the test email
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public MailController(@NotNull final Mailer mailer, @NotNull final CurrentUser currentUser) {
        this.mailer = Objects.requireNonNull(mailer, "mailer");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Sends a test email.
     *
     * @param body where to send it
     * @return where it went
     */
    @NotNull
    @Operation(summary = "Sends a test email", description = "Sends a short email through the stored email server, "
            + "to the given address or the administrator's own, and waits for the email server's answer (at most 10 "
            + "seconds per step), so the administrator learns at once whether the settings work.")
    @ApiResponse(responseCode = "200", description = "The email server took the email.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "409", description = "No email server is set up.")
    @ApiResponse(responseCode = "422", description = "The address is invalid, or none was given and the "
            + "administrator has none.")
    @ApiResponse(responseCode = "502", description = "The email server cannot be reached or refused the email; the "
            + "detail says what it answered.")
    @PostMapping(path = "/test", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MailViews.Sent sendTest(@NotNull @RequestBody final MailViews.SendTest body) {
        return new MailViews.Sent(this.mailer.sendTest(this.currentUser.require(), body.to()));
    }
}
