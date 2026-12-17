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

package de.splatgames.parison.server.identity.account.web.v1;

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.service.AccountMapper;
import de.splatgames.parison.server.identity.account.service.AccountService;
import de.splatgames.parison.server.platform.host.HostCli;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Offers the one-time setup of a fresh server at {@code /api/v1/setup}.
 *
 * <p>While no account exists, anyone who can reach the server creates the first administrator here, and tells the
 * server the address people open it at. The answer names the command that prints a recovery link on the host, so the
 * administrator knows the way back in before they ever need it. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Setup", description = "The one-time setup of a fresh server.")
@RestController
@RequestMapping(path = "/api/v1/setup", produces = MediaType.APPLICATION_JSON_VALUE)
public class SetupController {

    /**
     * Creates accounts.
     */
    @NotNull
    private final AccountService accounts;

    /**
     * Creates the controller.
     *
     * @param accounts creates accounts
     * @throws NullPointerException if {@code accounts} is {@code null}
     */
    public SetupController(@NotNull final AccountService accounts) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
    }

    /**
     * Tells whether the server still needs its first administrator.
     *
     * <p>The answer also sets the CSRF cookie, so a fresh shell can send the setup request right after it.
     *
     * @param csrf the CSRF token of the request, loaded so its cookie is sent
     * @return whether setup is required
     */
    @NotNull
    @Operation(summary = "Tells whether setup is required", description = "True while the server has no account. "
            + "The answer also sets the XSRF-TOKEN cookie.")
    @ApiResponse(responseCode = "200", description = "The setup status.")
    @GetMapping
    public AccountViews.SetupStatus status(@NotNull final CsrfToken csrf) {
        csrf.getToken();
        return new AccountViews.SetupStatus(this.accounts.setupRequired());
    }

    /**
     * Creates the first administrator.
     *
     * @param body the administrator and the public address
     * @return the administrator and the recovery command
     */
    @NotNull
    @Operation(summary = "Creates the first administrator", description = "Works only while the server has no "
            + "account; two setups at the same time cannot both succeed. Stores the public address if one is "
            + "given. Log in afterwards at /api/v1/session.")
    @ApiResponse(responseCode = "201", description = "The administrator and the recovery command.")
    @ApiResponse(responseCode = "409", description = "The server is already set up.")
    @ApiResponse(responseCode = "422", description = "A value is missing or breaks a rule.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountViews.SetupResult setup(@NotNull @RequestBody final AccountViews.Setup body) {
        final AccountViews.User user = AccountMapper.user(this.accounts.setup(body.username(), body.displayName(),
                body.password(), body.publicUrl()));
        return new AccountViews.SetupResult(user, HostCli.recoveryCommand(user.username()));
    }
}
